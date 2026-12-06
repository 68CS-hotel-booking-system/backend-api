package com.team.hotelbooking.identity.integration;

import static com.team.hotelbooking.identity.integration.IdentityAccountFixture.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.team.hotelbooking.identity.application.command.RegisterCommand;
import com.team.hotelbooking.identity.application.command.ResendUserVerificationEmailCommand;
import com.team.hotelbooking.identity.application.port.OpaqueTokens;
import com.team.hotelbooking.identity.application.port.PasswordHasher;
import com.team.hotelbooking.identity.application.port.VerificationEmailQueue;
import com.team.hotelbooking.identity.application.usecase.RegisterUseCase;
import com.team.hotelbooking.identity.application.usecase.ResendUserVerificationEmailUseCase;
import com.team.hotelbooking.identity.application.usecase.VerifyEmailUseCase;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.support.config.TestcontainersConfiguration;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Tag("identity-verification")
@DisplayName("Đăng ký và xác minh email với PostgreSQL, giả lập kênh gửi email")
class RegistrationVerificationIntegrationTests {
  private static final UUID ADMIN_ID = UUID.fromString("1d600000-0000-4000-8000-000000000001");
  private static final String EMAIL = "registration-priority@identity-priority.test";
  private static final RegisterCommand COMMAND =
      new RegisterCommand(EMAIL, "new-password", "Khách đăng ký", "0986666002");
  @Autowired private RegisterUseCase register;
  @Autowired private VerifyEmailUseCase verifyEmail;
  @Autowired private ResendUserVerificationEmailUseCase resend;
  @Autowired private OpaqueTokens tokens;
  @Autowired private PasswordHasher passwords;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private MockMvc mvc;
  @MockitoBean private Clock clock;
  @MockitoBean private VerificationEmailQueue emails;
  private IdentityAccountFixture fixture;
  private UUID registeredId;

  @BeforeEach
  void seedAdministrator() {
    given(clock.instant()).willReturn(NOW);
    given(clock.getZone()).willReturn(ZoneOffset.UTC);
    fixture = new IdentityAccountFixture(jdbc, passwords);
    fixture.verifiedUser(ADMIN_ID, "+84986666001", "ADMIN", "CUSTOMER");
  }

  @AfterEach
  void removeFaultInjectionAndAccounts() {
    jdbc.execute("DROP TRIGGER IF EXISTS identity_verification_fault ON email_verification_tokens");
    jdbc.execute("DROP FUNCTION IF EXISTS identity_verification_fault()");
    for (UUID id : jdbc.queryForList("SELECT id FROM users WHERE email = ?", UUID.class, EMAIL)) {
      fixture.removeUsers(id);
    }
    fixture.removeUsers(ADMIN_ID);
  }

  @Test
  @Tag("UC-003")
  @Tag("UC-004")
  @DisplayName("Tài khoản đăng ký ở pending, token xác minh kích hoạt và cấp JWT dùng được")
  void shouldActivateRegisteredAccountWhenEmailTokenIsConsumed() throws Exception {
    // Given
    String raw = registerPendingAccount();
    assertThat(
            jdbc.queryForObject(
                "SELECT status::text FROM users WHERE id = ?", String.class, registeredId))
        .isEqualTo("pending");
    assertThat(
            jdbc.queryForObject(
                "SELECT token_hash FROM email_verification_tokens WHERE user_id = ?",
                String.class,
                registeredId))
        .isEqualTo(tokens.hash(raw))
        .isNotEqualTo(raw);

    // When
    var result = verifyEmail.execute(raw);

    // Then
    assertThat(result.accepted()).isTrue();
    assertThat(
            jdbc.queryForObject(
                "SELECT status::text FROM users WHERE id = ?", String.class, registeredId))
        .isEqualTo("active");
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM email_verification_tokens WHERE user_id = ? AND used_at IS NOT NULL",
                Long.class,
                registeredId))
        .isEqualTo(1L);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Long.class, registeredId))
        .isEqualTo(1L);
    mvc.perform(
            get("/api/v1/users/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + result.session().accessToken()))
        .andExpect(status().isOk());
    assertThatThrownBy(() -> verifyEmail.execute(raw))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.TOKEN_ALREADY_USED));
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Long.class, registeredId))
        .isEqualTo(1L);
  }

  @Test
  @Tag("UC-004")
  @DisplayName("Lỗi tiêu thụ token rollback trạng thái xác minh và không cấp refresh token")
  void shouldRollBackActivationWhenVerificationTokenWriteFails() {
    // Given
    String raw = registerPendingAccount();
    var before = jdbc.queryForMap("SELECT * FROM users WHERE id = ?", registeredId);
    jdbc.execute(
        """
        CREATE FUNCTION identity_verification_fault() RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN
          IF NEW.user_id = '%s'::uuid THEN
            RAISE EXCEPTION 'identity verification consumption fault';
          END IF;
          RETURN NEW;
        END;
        $$
        """
            .formatted(registeredId));
    jdbc.execute(
        """
        CREATE TRIGGER identity_verification_fault BEFORE UPDATE OF used_at ON email_verification_tokens
        FOR EACH ROW EXECUTE FUNCTION identity_verification_fault()
        """);

    // When / Then
    assertThatThrownBy(() -> verifyEmail.execute(raw))
        .isInstanceOf(DataAccessException.class)
        .hasStackTraceContaining("identity verification consumption fault");
    assertThat(jdbc.queryForMap("SELECT * FROM users WHERE id = ?", registeredId))
        .isEqualTo(before);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM email_verification_tokens WHERE user_id = ? AND used_at IS NOT NULL",
                Long.class,
                registeredId))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Long.class, registeredId))
        .isZero();
  }

  @Test
  @Tag("UC-003")
  @DisplayName("Lỗi lưu token xác minh rollback tài khoản mới và không xếp hàng email")
  void shouldRollBackRegistrationWhenVerificationTokenCannotBeStored() {
    // Given
    jdbc.execute(
        """
        CREATE FUNCTION identity_verification_fault() RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN
          IF EXISTS (SELECT 1 FROM users WHERE id = NEW.user_id AND email = 'registration-priority@identity-priority.test') THEN
            RAISE EXCEPTION 'identity registration token fault';
          END IF;
          RETURN NEW;
        END;
        $$
        """);
    jdbc.execute(
        """
        CREATE TRIGGER identity_verification_fault BEFORE INSERT ON email_verification_tokens
        FOR EACH ROW EXECUTE FUNCTION identity_verification_fault()
        """);

    // When / Then
    assertThatThrownBy(() -> register.execute(COMMAND))
        .isInstanceOf(DataAccessException.class)
        .hasStackTraceContaining("identity registration token fault");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Long.class, EMAIL))
        .isZero();
    verifyNoInteractions(emails);
  }

  @Test
  @DisplayName("Gửi lại sau cooldown thu hồi email cũ; chỉ token mới có thể xác minh")
  void shouldAcceptOnlyReplacementTokenWhenVerificationEmailIsResent() {
    // Given
    String oldRaw = registerPendingAccount();
    given(clock.instant()).willReturn(NOW.plusSeconds(300));

    // When
    var result = resend.execute(new ResendUserVerificationEmailCommand(ADMIN_ID, registeredId));

    // Then
    assertThat(result.accepted()).isTrue();
    var rawTokens = ArgumentCaptor.forClass(String.class);
    verify(emails, times(2)).enqueue(eq(registeredId), eq(EMAIL), rawTokens.capture(), any());
    String replacement = rawTokens.getAllValues().getLast();
    assertThat(replacement).isNotEqualTo(oldRaw);
    assertThatThrownBy(() -> verifyEmail.execute(oldRaw))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.TOKEN_INVALID));
    assertThat(verifyEmail.execute(replacement).accepted()).isTrue();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Long.class, registeredId))
        .isEqualTo(1L);
  }

  private String registerPendingAccount() {
    registeredId = register.execute(COMMAND).id();
    var raw = ArgumentCaptor.forClass(String.class);
    verify(emails).enqueue(eq(registeredId), eq(EMAIL), raw.capture(), any());
    return raw.getValue();
  }
}
