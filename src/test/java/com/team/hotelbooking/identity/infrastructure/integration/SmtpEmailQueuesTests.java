package com.team.hotelbooking.identity.infrastructure.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessagePreparator;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@DisplayName("Adapter email: gửi sau commit và cô lập lỗi SMTP")
class SmtpEmailQueuesTests {
  enum EmailKind {
    VERIFICATION,
    PASSWORD_RESET
  }

  private static final UUID USER_ID = UUID.fromString("1d000000-0000-4000-8000-000000000005");
  private static final Instant EXPIRES_AT = Instant.parse("2026-12-06T12:00:00Z");

  @AfterEach
  void clearTransactionState() {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.clearSynchronization();
    }
    TransactionSynchronizationManager.setActualTransactionActive(false);
  }

  @ParameterizedTest
  @EnumSource(EmailKind.class)
  @DisplayName("Email đặt token đã mã hóa trong fragment của liên kết, không dùng query")
  void shouldEncodeTokenInFragmentWhenEmailIsSent(EmailKind kind) throws Exception {
    // Given
    JavaMailSender mail = mock(JavaMailSender.class);
    AtomicReference<MimeMessage> sent = captureMessage(mail);
    beginTransaction();
    enqueue(kind, mail, new SyncTaskExecutor(), "tok+en/1=2&3#4%20end");

    // When
    commit();

    // Then
    assertThat(sent.get()).isNotNull();
    String body = text(sent.get().getContent());
    String path = kind == EmailKind.VERIFICATION ? "verify-email" : "reset-password";
    assertThat(body)
        .contains("http://localhost:5173/" + path + "#token=tok%2Ben%2F1%3D2%263%234%2520end")
        .doesNotContain("?token=");
    assertThat(sent.get().getAllRecipients())
        .extracting(Object::toString)
        .containsExactly("user@example.com");
  }

  @ParameterizedTest
  @EnumSource(EmailKind.class)
  @DisplayName("Commit chỉ giao email cho executor, không gửi SMTP trên thread gọi")
  void shouldDispatchEmailAsynchronouslyWhenTransactionCommits(EmailKind kind) {
    // Given
    JavaMailSender mail = mock(JavaMailSender.class);
    List<Runnable> submitted = new ArrayList<>();
    beginTransaction();
    enqueue(kind, mail, submitted::add, "token");
    assertThat(submitted).isEmpty();
    verifyNoInteractions(mail);

    // When
    commit();

    // Then
    assertThat(submitted).hasSize(1);
    verifyNoInteractions(mail);
  }

  @ParameterizedTest
  @EnumSource(EmailKind.class)
  @DisplayName("Rollback không giao tác vụ gửi email cho executor")
  void shouldNotDispatchEmailWhenTransactionRollsBack(EmailKind kind) {
    // Given
    JavaMailSender mail = mock(JavaMailSender.class);
    List<Runnable> submitted = new ArrayList<>();
    beginTransaction();
    enqueue(kind, mail, submitted::add, "token");

    // When
    for (var synchronization : TransactionSynchronizationManager.getSynchronizations()) {
      synchronization.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
    }

    // Then
    assertThat(submitted).isEmpty();
    verifyNoInteractions(mail);
  }

  @ParameterizedTest
  @EnumSource(EmailKind.class)
  @DisplayName("Lỗi SMTP trong tác vụ nền được cô lập khỏi luồng gọi")
  void shouldContainDeliveryFailureWhenSmtpIsUnavailable(EmailKind kind) {
    // Given
    JavaMailSender mail = mock(JavaMailSender.class);
    willThrow(new MailSendException("SMTP unavailable"))
        .given(mail)
        .send(any(MimeMessagePreparator.class));
    List<Runnable> submitted = new ArrayList<>();
    beginTransaction();
    enqueue(kind, mail, submitted::add, "token");
    commit();
    assertThat(submitted).hasSize(1);

    // When / Then
    assertThatCode(() -> submitted.getFirst().run()).doesNotThrowAnyException();
    verify(mail).send(any(MimeMessagePreparator.class));
  }

  @ParameterizedTest
  @EnumSource(EmailKind.class)
  @DisplayName("Executor đầy không làm commit đã hoàn tất bị báo thất bại")
  void shouldContainDispatchFailureWhenExecutorRejectsTask(EmailKind kind) {
    // Given
    JavaMailSender mail = mock(JavaMailSender.class);
    TaskExecutor rejected =
        task -> {
          throw new TaskRejectedException("Queue full");
        };
    beginTransaction();
    enqueue(kind, mail, rejected, "token");

    // When / Then
    assertThatCode(SmtpEmailQueuesTests::commit).doesNotThrowAnyException();
    verifyNoInteractions(mail);
  }

  @Test
  @DisplayName("Cấu hình Spring tạo được cả hai adapter với applicationTaskExecutor")
  void shouldWireEmailAdaptersWhenApplicationExecutorIsAvailable() {
    // Given
    var contextRunner =
        new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TaskExecutionAutoConfiguration.class))
            .withBean(JavaMailSender.class, () -> mock(JavaMailSender.class))
            .withUserConfiguration(
                SmtpPasswordResetEmailQueue.class, SmtpVerificationEmailQueue.class)
            .withPropertyValues(
                "auth.password-reset-url=http://localhost:5173/reset-password",
                "auth.verification-url=http://localhost:5173/verify-email",
                "auth.mail-from=noreply@hotel.test");

    // When / Then
    contextRunner.run(
        context -> {
          assertThat(context.getStartupFailure()).isNull();
          assertThat(context.containsBean("applicationTaskExecutor")).isTrue();
          assertThat(context.getBeansOfType(SmtpPasswordResetEmailQueue.class)).hasSize(1);
          assertThat(context.getBeansOfType(SmtpVerificationEmailQueue.class)).hasSize(1);
        });
  }

  private void enqueue(
      EmailKind kind, JavaMailSender mail, TaskExecutor executor, String rawToken) {
    if (kind == EmailKind.VERIFICATION) {
      new SmtpVerificationEmailQueue(
              mail, executor, "noreply@hotel.test", "http://localhost:5173/verify-email")
          .enqueue(USER_ID, "user@example.com", rawToken, EXPIRES_AT);
    } else {
      new SmtpPasswordResetEmailQueue(
              mail, executor, "http://localhost:5173/reset-password", "noreply@hotel.test")
          .enqueue(USER_ID, "user@example.com", rawToken, EXPIRES_AT);
    }
  }

  private static void beginTransaction() {
    TransactionSynchronizationManager.initSynchronization();
    TransactionSynchronizationManager.setActualTransactionActive(true);
  }

  private static void commit() {
    for (var synchronization : TransactionSynchronizationManager.getSynchronizations()) {
      synchronization.afterCommit();
    }
  }

  private static AtomicReference<MimeMessage> captureMessage(JavaMailSender mail) {
    AtomicReference<MimeMessage> captured = new AtomicReference<>();
    willAnswer(
            invocation -> {
              MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
              invocation.<MimeMessagePreparator>getArgument(0).prepare(message);
              captured.set(message);
              return null;
            })
        .given(mail)
        .send(any(MimeMessagePreparator.class));
    return captured;
  }

  private static String text(Object content) throws Exception {
    if (content instanceof String value) {
      return value;
    }
    if (content instanceof MimeMultipart multipart) {
      StringBuilder value = new StringBuilder();
      for (int i = 0; i < multipart.getCount(); i++) {
        value.append(text(multipart.getBodyPart(i).getContent()));
      }
      return value.toString();
    }
    return "";
  }
}
