package com.team.hotelbooking.identity.application.usecase.impl;

import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.team.hotelbooking.identity.application.command.LoginCommand;
import com.team.hotelbooking.identity.application.port.AccessTokens;
import com.team.hotelbooking.identity.application.port.OpaqueTokens;
import com.team.hotelbooking.identity.application.port.PasswordHasher;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.identity.domain.model.RefreshToken;
import com.team.hotelbooking.identity.domain.model.User;
import com.team.hotelbooking.identity.domain.repository.RefreshTokenRepository;
import com.team.hotelbooking.identity.domain.repository.UserRepository;
import com.team.hotelbooking.identity.infrastructure.security.SlidingWindowLoginAttemptThrottle;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@Tag("UC-001")
@DisplayName("Đăng nhập bằng mật khẩu và tạo phiên")
class LoginServiceTests {
  private static final String PASSWORD = "valid-password";
  @Mock private UserRepository users;
  @Mock private PasswordHasher passwords;
  @Mock private AccessTokens accessTokens;
  @Mock private OpaqueTokens opaqueTokens;
  @Mock private RefreshTokenRepository refreshTokens;
  private LoginService service;

  @BeforeEach
  void setUp() {
    var issuer =
        new LoginSessionIssuer(
            accessTokens,
            opaqueTokens,
            refreshTokens,
            Clock.fixed(NOW, ZoneOffset.UTC),
            Duration.ofDays(7));
    service = new LoginService(users, passwords, issuer, "dummy-password-hash");
  }

  @ParameterizedTest(name = "Ghi nhớ đăng nhập = {0}")
  @ValueSource(booleans = {false, true})
  @DisplayName("Đăng nhập đúng tạo phiên mới và chỉ lưu hash của refresh token")
  void shouldIssueSessionWhenCredentialsAreValid(boolean rememberMe) {
    // Given
    User user = IdentityTestFixtures.activeUser();
    given(users.findByEmail(user.email())).willReturn(Optional.of(user));
    given(passwords.matches(PASSWORD, user.passwordHash())).willReturn(true);
    given(users.findByIdForUpdate(user.id())).willReturn(Optional.of(user));
    given(accessTokens.issue(user, NOW))
        .willReturn(new AccessTokens.IssuedToken("access-token", NOW.plusSeconds(900)));
    given(opaqueTokens.generate())
        .willReturn(new OpaqueTokens.IssuedToken("raw-refresh", "refresh-hash"));

    // When
    var result = service.execute(new LoginCommand("  GUEST@example.com  ", PASSWORD, rememberMe));

    // Then
    assertThat(result.user().id()).isEqualTo(user.id());
    assertThat(result.accessToken()).isEqualTo("access-token");
    assertThat(result.refreshToken()).isEqualTo("raw-refresh");
    assertThat(result.rememberMe()).isEqualTo(rememberMe);
    assertThat(result.refreshExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));
    var saved = ArgumentCaptor.forClass(RefreshToken.class);
    verify(refreshTokens).add(saved.capture());
    assertThat(saved.getValue().userId()).isEqualTo(user.id());
    assertThat(saved.getValue().tokenHash()).isEqualTo("refresh-hash");
    assertThat(saved.getValue().expiresAt()).isEqualTo(result.refreshExpiresAt());
    assertThat(saved.getValue().rememberMe()).isEqualTo(rememberMe);
    assertThat(saved.getValue().revoked()).isFalse();
  }

  @ParameterizedTest(name = "Email đã tồn tại = {0}")
  @ValueSource(booleans = {false, true})
  @DisplayName("Sai mật khẩu và email không tồn tại cùng trả INVALID_CREDENTIALS")
  void shouldRejectCredentialsWithoutRevealingWhetherEmailExists(boolean emailExists) {
    // Given
    User user = IdentityTestFixtures.activeUser();
    given(users.findByEmail(user.email()))
        .willReturn(emailExists ? Optional.of(user) : Optional.empty());
    String hash = emailExists ? user.passwordHash() : "dummy-password-hash";
    given(passwords.matches(PASSWORD, hash)).willReturn(false);

    // When / Then
    assertThatThrownBy(() -> service.execute(new LoginCommand(user.email(), PASSWORD)))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.INVALID_CREDENTIALS));
    // Vẫn kiểm hash giả cho email không tồn tại, không bỏ qua bước kiểm mật khẩu.
    verify(passwords).matches(PASSWORD, hash);
    verifyNoInteractions(accessTokens, opaqueTokens, refreshTokens);
  }

  @Test
  @DisplayName("Từ chối đăng nhập nếu mật khẩu thay đổi trong lúc kiểm thông tin")
  void shouldRejectLoginWhenPasswordChangesBeforeUserLockIsAcquired() {
    // Given
    User before = IdentityTestFixtures.activeUser();
    User after = before.resetPassword("changed-password-hash", NOW);
    given(users.findByEmail(before.email())).willReturn(Optional.of(before));
    given(passwords.matches(PASSWORD, before.passwordHash())).willReturn(true);
    given(users.findByIdForUpdate(before.id())).willReturn(Optional.of(after));

    // When / Then
    assertThatThrownBy(() -> service.execute(new LoginCommand(before.email(), PASSWORD)))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.INVALID_CREDENTIALS));
    verifyNoInteractions(accessTokens, opaqueTokens, refreshTokens);
  }

  @ParameterizedTest
  @EnumSource(
      value = User.Status.class,
      names = {"BANNED", "INACTIVE", "PENDING"})
  @DisplayName("Không cấp phiên cho tài khoản bị khóa hoặc chưa xác minh")
  void shouldRejectLoginWhenAccountCannotSignIn(User.Status status) {
    // Given
    User user = IdentityTestFixtures.userWithStatus(status);
    given(users.findByEmail(user.email())).willReturn(Optional.of(user));
    given(passwords.matches(PASSWORD, user.passwordHash())).willReturn(true);
    given(users.findByIdForUpdate(user.id())).willReturn(Optional.of(user));
    IdentityErrorCode expected =
        status == User.Status.PENDING
            ? IdentityErrorCode.EMAIL_NOT_VERIFIED
            : IdentityErrorCode.ACCOUNT_LOCKED;

    // When / Then
    assertThatThrownBy(() -> service.execute(new LoginCommand(user.email(), PASSWORD)))
        .isInstanceOfSatisfying(
            IdentityException.class, error -> assertThat(error.code()).isEqualTo(expected));
    verifyNoInteractions(accessTokens, opaqueTokens, refreshTokens);
  }

  @ParameterizedTest(name = "Email tồn tại = {0}")
  @ValueSource(booleans = {false, true})
  @DisplayName(
      "NFR-003: Cho phép tối đa 10 lần sai/60s theo cặp IP+email, lần 11 trả RATE_LIMIT_EXCEEDED và tự phục hồi khi hết cửa sổ")
  void shouldThrottleAfterTenFailedAttemptsAndRecoverAfterWindow(boolean emailExists) {
    // Given
    AtomicReference<Instant> currentTime = new AtomicReference<>(NOW);
    Clock mutableClock =
        new Clock() {
          @Override
          public ZoneId getZone() {
            return ZoneOffset.UTC;
          }

          @Override
          public Clock withZone(ZoneId zone) {
            return this;
          }

          @Override
          public Instant instant() {
            return currentTime.get();
          }
        };
    var throttle = new SlidingWindowLoginAttemptThrottle(mutableClock, 10, Duration.ofSeconds(60));
    var issuer =
        new LoginSessionIssuer(
            accessTokens, opaqueTokens, refreshTokens, mutableClock, Duration.ofDays(7));
    var throttledService =
        new LoginService(users, passwords, issuer, "dummy-password-hash", throttle);

    User user = IdentityTestFixtures.activeUser();
    given(users.findByEmail(user.email()))
        .willReturn(emailExists ? Optional.of(user) : Optional.empty());
    String hash = emailExists ? user.passwordHash() : "dummy-password-hash";
    given(passwords.matches("wrong-password", hash)).willReturn(false);

    // 10 lần sai trong cửa sổ 60s (gồm biến thể hoa/thường và khoảng trắng) -> INVALID_CREDENTIALS
    for (int i = 0; i < 10; i++) {
      String emailVariant = i % 2 == 0 ? user.email() : "  " + user.email().toUpperCase() + "  ";
      assertThatThrownBy(
              () ->
                  throttledService.execute(
                      new LoginCommand(emailVariant, "wrong-password", false, "203.0.113.10")))
          .isInstanceOfSatisfying(
              IdentityException.class,
              error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.INVALID_CREDENTIALS));
      currentTime.set(currentTime.get().plusSeconds(1));
    }

    // Lần thứ 11 trong cửa sổ 60s -> RATE_LIMIT_EXCEEDED (429)
    assertThatThrownBy(
            () ->
                throttledService.execute(
                    new LoginCommand(user.email(), "wrong-password", false, "203.0.113.10")))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.RATE_LIMIT_EXCEEDED));

    // Cặp IP khác vẫn thử được bình thường
    assertThatThrownBy(
            () ->
                throttledService.execute(
                    new LoginCommand(user.email(), "wrong-password", false, "203.0.113.11")))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.INVALID_CREDENTIALS));

    // Tiến đồng hồ qua cửa sổ 60s -> phục hồi, không khóa vĩnh viễn
    currentTime.set(NOW.plusSeconds(61));
    if (emailExists) {
      given(passwords.matches(PASSWORD, user.passwordHash())).willReturn(true);
      given(users.findByIdForUpdate(user.id())).willReturn(Optional.of(user));
      given(accessTokens.issue(user, currentTime.get()))
          .willReturn(
              new AccessTokens.IssuedToken("access-token", currentTime.get().plusSeconds(900)));
      given(opaqueTokens.generate())
          .willReturn(new OpaqueTokens.IssuedToken("raw-refresh", "refresh-hash"));

      var recovered =
          throttledService.execute(new LoginCommand(user.email(), PASSWORD, false, "203.0.113.10"));
      assertThat(recovered.accessToken()).isEqualTo("access-token");
    } else {
      assertThatThrownBy(
              () ->
                  throttledService.execute(
                      new LoginCommand(user.email(), "wrong-password", false, "203.0.113.10")))
          .isInstanceOfSatisfying(
              IdentityException.class,
              error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.INVALID_CREDENTIALS));
    }
  }
}
