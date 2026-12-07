package com.team.hotelbooking.identity.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

import com.team.hotelbooking.identity.application.command.LoginCommand;
import com.team.hotelbooking.identity.application.command.ResetPasswordCommand;
import com.team.hotelbooking.identity.application.port.OpaqueTokens;
import com.team.hotelbooking.identity.application.port.PasswordHasher;
import com.team.hotelbooking.identity.application.usecase.LoginUseCase;
import com.team.hotelbooking.identity.application.usecase.LogoutUseCase;
import com.team.hotelbooking.identity.application.usecase.RefreshTokenUseCase;
import com.team.hotelbooking.identity.application.usecase.ResetPasswordUseCase;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.identity.domain.model.PasswordResetToken;
import com.team.hotelbooking.identity.domain.repository.PasswordResetTokenRepository;
import com.team.hotelbooking.support.config.TestcontainersConfiguration;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@DisplayName("Vòng đời phiên và rollback qua use case có transaction, PostgreSQL thật")
class AuthSessionIntegrationTests {
  private static final Instant NOW = Instant.parse("2026-12-06T07:30:00Z");
  private static final UUID USER_ID = UUID.fromString("1d200000-0000-4000-8000-000000000001");
  private static final UUID RESET_ID = UUID.fromString("1d200000-0000-4000-8000-000000000002");
  private static final String EMAIL = "session-identity-it@example.com";
  private static final String OLD_PASSWORD = "old-password";
  private static final String NEW_PASSWORD = "new-password";
  private static final String RESET_TOKEN = "r".repeat(43);
  @Autowired private LoginUseCase login;
  @Autowired private LogoutUseCase logout;
  @Autowired private RefreshTokenUseCase refresh;
  @Autowired private ResetPasswordUseCase reset;
  @Autowired private PasswordResetTokenRepository resetTokens;
  @Autowired private PasswordHasher passwords;
  @Autowired private OpaqueTokens tokens;
  @Autowired private JdbcTemplate jdbc;
  @MockitoBean private Clock clock;
  private String originalPasswordHash;

  @BeforeEach
  void seedVerifiedUser() {
    given(clock.instant()).willReturn(NOW);
    given(clock.getZone()).willReturn(ZoneOffset.UTC);
    originalPasswordHash = passwords.hash(OLD_PASSWORD);
    jdbc.update(
        """
        INSERT INTO users (id, email, password_hash, full_name, phone, status,
                           email_verified_at, auth_version, version)
        VALUES (?, ?, ?, 'Khách kiểm thử phiên', '+84982222333', 'active', ?, 3, 0)
        """,
        USER_ID,
        EMAIL,
        originalPasswordHash,
        Timestamp.from(NOW.minusSeconds(3600)));
    jdbc.update(
        "INSERT INTO user_roles (user_id, role_id) SELECT ?, id FROM roles WHERE role_key = 'CUSTOMER'",
        USER_ID);
  }

  @AfterEach
  void removeFaultInjectionAndOwnedData() {
    jdbc.execute("DROP TRIGGER IF EXISTS identity_test_fail_reset ON password_reset_tokens");
    jdbc.execute("DROP FUNCTION IF EXISTS identity_test_fail_reset()");
    jdbc.update("DELETE FROM password_reset_tokens WHERE user_id = ?", USER_ID);
    jdbc.update("DELETE FROM refresh_tokens WHERE user_id = ?", USER_ID);
    jdbc.update("DELETE FROM user_roles WHERE user_id = ?", USER_ID);
    jdbc.update("DELETE FROM users WHERE id = ?", USER_ID);
  }

  @Test
  @Tag("auth-session")
  @DisplayName("Replay refresh token commit việc thu hồi family dù use case ném lỗi")
  void shouldCommitFamilyRevocationWhenUsedRefreshTokenIsReplayed() {
    // Given
    var firstSession = login.execute(new LoginCommand(EMAIL, OLD_PASSWORD, true));
    refresh.execute(firstSession.refreshToken());
    var otherSession = login.execute(new LoginCommand(EMAIL, OLD_PASSWORD, false));
    UUID family =
        jdbc.queryForObject(
            "SELECT family_id FROM refresh_tokens WHERE token_hash = ?",
            UUID.class,
            tokens.hash(firstSession.refreshToken()));

    // When / Then
    assertThatThrownBy(() -> refresh.execute(firstSession.refreshToken()))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.REFRESH_TOKEN_REUSED));

    // Đọc ngoài transaction của use case để chứng minh revoke đã commit.
    assertThat(
            jdbc.queryForList(
                "SELECT revoked FROM refresh_tokens WHERE family_id = ?", Boolean.class, family))
        .hasSize(2)
        .containsOnly(true);
    assertThat(
            jdbc.queryForObject(
                "SELECT revoked FROM refresh_tokens WHERE token_hash = ?",
                Boolean.class,
                tokens.hash(otherSession.refreshToken())))
        .isFalse();
  }

  @Test
  @Tag("UC-002")
  @DisplayName(
      "Đặt lại mật khẩu lưu hash mới, tăng authVersion và thu hồi mọi phiên của người dùng")
  void shouldRevokeAllSessionsWhenPasswordResetCommits() {
    // Given
    login.execute(new LoginCommand(EMAIL, OLD_PASSWORD, true));
    login.execute(new LoginCommand(EMAIL, OLD_PASSWORD, false));
    seedResetToken();

    // When
    var result = reset.execute(new ResetPasswordCommand(RESET_TOKEN, NEW_PASSWORD));

    // Then
    assertThat(result.reset()).isTrue();
    String storedHash =
        jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, USER_ID);
    assertThat(passwords.matches(NEW_PASSWORD, storedHash)).isTrue();
    assertThat(passwords.matches(OLD_PASSWORD, storedHash)).isFalse();
    assertThat(
            jdbc.queryForObject("SELECT auth_version FROM users WHERE id = ?", Long.class, USER_ID))
        .isEqualTo(4L);
    assertThat(
            jdbc.queryForObject(
                    "SELECT used_at FROM password_reset_tokens WHERE id = ?",
                    Timestamp.class,
                    RESET_ID)
                .toInstant())
        .isEqualTo(NOW);
    assertThat(
            jdbc.queryForList(
                "SELECT revoked FROM refresh_tokens WHERE user_id = ?", Boolean.class, USER_ID))
        .hasSize(2)
        .containsOnly(true);
  }

  @Test
  @Tag("UC-002")
  @DisplayName("Token đặt lại mật khẩu chỉ được sử dụng một lần sau commit")
  void shouldRejectResetWhenTokenHasAlreadyBeenConsumed() {
    // Given
    seedResetToken();
    reset.execute(new ResetPasswordCommand(RESET_TOKEN, NEW_PASSWORD));

    // When / Then
    assertThatThrownBy(
            () -> reset.execute(new ResetPasswordCommand(RESET_TOKEN, "another-password")))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.TOKEN_ALREADY_USED));
    assertThat(
            jdbc.queryForObject("SELECT auth_version FROM users WHERE id = ?", Long.class, USER_ID))
        .isEqualTo(4L);
    assertThat(
            passwords.matches(
                NEW_PASSWORD,
                jdbc.queryForObject(
                    "SELECT password_hash FROM users WHERE id = ?", String.class, USER_ID)))
        .isTrue();
  }

  @Test
  @Tag("UC-002")
  @DisplayName("Lỗi ghi nhận token đã dùng rollback cả mật khẩu, authVersion và thu hồi phiên")
  void shouldRollBackPasswordAndSessionsWhenResetTokenConsumptionFails() {
    // Given
    login.execute(new LoginCommand(EMAIL, OLD_PASSWORD));
    seedResetToken();
    jdbc.execute(
        """
        CREATE FUNCTION identity_test_fail_reset() RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN
          IF NEW.id = '1d200000-0000-4000-8000-000000000002'::uuid THEN
            RAISE EXCEPTION 'identity reset test fault';
          END IF;
          RETURN NEW;
        END;
        $$
        """);
    jdbc.execute(
        """
        CREATE TRIGGER identity_test_fail_reset BEFORE UPDATE OF used_at ON password_reset_tokens
        FOR EACH ROW EXECUTE FUNCTION identity_test_fail_reset()
        """);

    // When / Then
    assertThatThrownBy(() -> reset.execute(new ResetPasswordCommand(RESET_TOKEN, NEW_PASSWORD)))
        .isInstanceOf(DataAccessException.class);
    assertThat(
            jdbc.queryForObject(
                "SELECT password_hash FROM users WHERE id = ?", String.class, USER_ID))
        .isEqualTo(originalPasswordHash);
    assertThat(
            jdbc.queryForObject("SELECT auth_version FROM users WHERE id = ?", Long.class, USER_ID))
        .isEqualTo(3L);
    assertThat(
            jdbc.queryForObject(
                "SELECT used_at FROM password_reset_tokens WHERE id = ?",
                Timestamp.class,
                RESET_ID))
        .isNull();
    assertThat(
            jdbc.queryForList(
                "SELECT revoked FROM refresh_tokens WHERE user_id = ?", Boolean.class, USER_ID))
        .containsExactly(false);
  }

  @Test
  @Tag("UC-006")
  @DisplayName("Đăng xuất phiên đã xoay chỉ thu hồi family đó, giữ phiên đăng nhập khác")
  void shouldPreserveOtherSessionsWhenRotatedSessionIsLoggedOut() {
    // Given
    var session = login.execute(new LoginCommand(EMAIL, OLD_PASSWORD));
    refresh.execute(session.refreshToken());
    var other = login.execute(new LoginCommand(EMAIL, OLD_PASSWORD));
    UUID family =
        jdbc.queryForObject(
            "SELECT family_id FROM refresh_tokens WHERE token_hash = ?",
            UUID.class,
            tokens.hash(session.refreshToken()));

    // When
    logout.execute(session.refreshToken());

    // Then
    assertThat(
            jdbc.queryForList(
                "SELECT revoked FROM refresh_tokens WHERE family_id = ?", Boolean.class, family))
        .hasSize(2)
        .containsOnly(true);
    assertThat(
            jdbc.queryForObject(
                "SELECT revoked FROM refresh_tokens WHERE token_hash = ?",
                Boolean.class,
                tokens.hash(other.refreshToken())))
        .isFalse();
  }

  private void seedResetToken() {
    resetTokens.add(
        new PasswordResetToken(
            RESET_ID, USER_ID, tokens.hash(RESET_TOKEN), NOW.plusSeconds(1800), NOW, null, false));
  }
}
