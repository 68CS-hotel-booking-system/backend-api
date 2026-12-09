package com.team.hotelbooking.booking.infrastructure.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.team.hotelbooking.booking.domain.model.Booking;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessagePreparator;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class SmtpBookingConfirmationEmailQueueTests {
  private final JavaMailSender mail = mock(JavaMailSender.class);
  private final Booking booking = mock(Booking.class);
  private final List<Runnable> tasks = new ArrayList<>();
  private final SmtpBookingConfirmationEmailQueue queue =
      new SmtpBookingConfirmationEmailQueue(mail, tasks::add, "noreply@hotel.test");

  @AfterEach
  void clearTransaction() {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.clearSynchronization();
    }
    TransactionSynchronizationManager.setActualTransactionActive(false);
  }

  @Test
  void shouldRejectEnqueueWithoutTransaction() {
    assertThatThrownBy(() -> queue.enqueue(booking)).isInstanceOf(IllegalStateException.class);
    assertThat(tasks).isEmpty();
  }

  @Test
  void shouldDispatchOnlyAfterCommitAndSendSnapshotToBooker() throws Exception {
    stubBooking();
    AtomicReference<MimeMessage> sent = new AtomicReference<>();
    doAnswer(
            invocation -> {
              MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
              invocation.<MimeMessagePreparator>getArgument(0).prepare(message);
              sent.set(message);
              return null;
            })
        .when(mail)
        .send(any(MimeMessagePreparator.class));

    beginTransaction();
    queue.enqueue(booking);
    assertThat(tasks).isEmpty();
    verifyNoInteractions(mail);
    commit();
    assertThat(tasks).hasSize(1);
    verifyNoInteractions(mail);
    tasks.getFirst().run();

    assertThat(sent.get()).isNotNull();
    assertThat(sent.get().getAllRecipients())
        .extracting(Object::toString)
        .containsExactly("booker@example.com");
    assertThat(sent.get().getSubject()).contains("BK-20261207-ABCDEFGH");
    assertThat((String) sent.get().getContent())
        .contains(
            "Nguyễn Văn Đặt",
            "Trần Thị Ở",
            "PENDING_PAYMENT",
            "08/12/2026 lúc 15:00",
            "10/12/2026 lúc 11:00",
            "14:00 / 12:00",
            "3 ngày, 2 đêm",
            "Deluxe King: 1 phòng",
            "2.000.000 VND",
            "200.000 VND",
            "1.800.000 VND",
            "00:15 ngày 08/12/2026",
            "Đơn chỉ được xác nhận sau khi");
  }

  @Test
  void shouldNotDispatchOnRollback() {
    beginTransaction();
    queue.enqueue(booking);
    TransactionSynchronizationManager.getSynchronizations()
        .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
    assertThat(tasks).isEmpty();
    verifyNoInteractions(mail);
  }

  @Test
  void shouldContainRejectedTaskAfterCommit() {
    TaskExecutor rejected =
        task -> {
          throw new TaskRejectedException("Queue full");
        };
    beginTransaction();
    new SmtpBookingConfirmationEmailQueue(mail, rejected, "noreply@hotel.test").enqueue(booking);
    assertThatCode(SmtpBookingConfirmationEmailQueueTests::commit).doesNotThrowAnyException();
    verifyNoInteractions(mail);
  }

  @Test
  void shouldContainSmtpFailure() {
    stubBooking();
    doThrow(new MailSendException("SMTP unavailable"))
        .when(mail)
        .send(any(MimeMessagePreparator.class));
    beginTransaction();
    queue.enqueue(booking);
    commit();
    assertThatCode(() -> tasks.getFirst().run()).doesNotThrowAnyException();
    org.mockito.Mockito.verify(mail).send(any(MimeMessagePreparator.class));
  }

  private void stubBooking() {
    when(booking.bookingCode()).thenReturn("BK-20261207-ABCDEFGH");
    when(booking.booker())
        .thenReturn(
            new Booking.ContactSnapshot("Nguyễn Văn Đặt", "booker@example.com", "0912345678"));
    when(booking.guest())
        .thenReturn(new Booking.ContactSnapshot("Trần Thị Ở", "guest@example.com", "0987654321"));
    when(booking.checkIn()).thenReturn(LocalDate.of(2026, 12, 8));
    when(booking.checkOut()).thenReturn(LocalDate.of(2026, 12, 10));
    when(booking.standardCheckInTime()).thenReturn(LocalTime.of(14, 0));
    when(booking.standardCheckOutTime()).thenReturn(LocalTime.NOON);
    when(booking.expectedCheckInTime()).thenReturn(LocalTime.of(15, 0));
    when(booking.expectedCheckOutTime()).thenReturn(LocalTime.of(11, 0));
    when(booking.days()).thenReturn(3);
    when(booking.nights()).thenReturn(2);
    when(booking.adults()).thenReturn(2);
    when(booking.children()).thenReturn(1);
    when(booking.currency()).thenReturn("VND");
    when(booking.roomSubtotalAmount()).thenReturn(2_000_000L);
    when(booking.discountAmount()).thenReturn(200_000L);
    when(booking.totalAmount()).thenReturn(1_800_000L);
    when(booking.expiresAt()).thenReturn(Instant.parse("2026-12-07T17:15:00Z"));
    Booking.BookingItem room = mock(Booking.BookingItem.class);
    when(room.roomTypeNameSnapshot()).thenReturn("Deluxe King");
    when(room.quantity()).thenReturn(1);
    when(booking.items()).thenReturn(List.of(room));
  }

  private static void beginTransaction() {
    TransactionSynchronizationManager.initSynchronization();
    TransactionSynchronizationManager.setActualTransactionActive(true);
  }

  private static void commit() {
    TransactionSynchronizationManager.getSynchronizations()
        .forEach(TransactionSynchronization::afterCommit);
  }
}
