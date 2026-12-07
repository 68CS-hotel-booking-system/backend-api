package com.team.hotelbooking.identity.application.usecase.impl;

import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.NOW;
import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.USER_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.team.hotelbooking.identity.application.command.ChangePasswordCommand;
import com.team.hotelbooking.identity.application.port.PasswordHasher;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.identity.domain.model.User;
import com.team.hotelbooking.identity.domain.repository.PasswordResetTokenRepository;
import com.team.hotelbooking.identity.domain.repository.RefreshTokenRepository;
import com.team.hotelbooking.identity.domain.repository.UserRepository;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@Tag("identity-password")
@DisplayName("Đổi mật khẩu bằng mật khẩu hiện tại")
class ChangePasswordServiceTests {
  private static final ChangePasswordCommand COMMAND =
      new ChangePasswordCommand(USER_ID, "old-password", "new-password");
  @Mock private UserRepository users;
  @Mock private PasswordHasher passwords;
  @Mock private RefreshTokenRepository refreshTokens;
  @Mock private PasswordResetTokenRepository resetTokens;
  private ChangePasswordService service;

  @BeforeEach
  void setUp() {
    service =
        new ChangePasswordService(
            users, passwords, refreshTokens, resetTokens, Clock.fixed(NOW, ZoneOffset.UTC));
  }

  @Test
  @DisplayName("Mật khẩu đúng cho phép lưu hash mới, tăng authVersion và thu hồi token")
  void shouldInvalidateOldTokensWhenCurrentPasswordIsCorrect() {
    // Given
    User user = IdentityTestFixtures.activeUser();
    given(users.findByIdForUpdate(USER_ID)).willReturn(Optional.of(user));
    given(passwords.matches("old-password", user.passwordHash())).willReturn(true);
    given(passwords.hash("new-password")).willReturn("new-password-hash");

    // When
    var result = service.execute(COMMAND);

    // Then
    var saved = ArgumentCaptor.forClass(User.class);
    verify(users).updatePassword(saved.capture());
    assertThat(result.changed()).isTrue();
    assertThat(saved.getValue().passwordHash()).isEqualTo("new-password-hash");
    assertThat(saved.getValue().authVersion()).isEqualTo(1L);
    assertThat(saved.getValue().updatedAt()).isEqualTo(NOW);
    assertThat(saved.getValue())
        .usingRecursiveComparison()
        .ignoringFields("passwordHash", "authVersion", "updatedAt")
        .isEqualTo(user);
    verify(resetTokens).revokeAllUnusedByUserId(USER_ID);
    verify(refreshTokens).revokeAllByUserId(USER_ID);
  }

  @Test
  @DisplayName("Sai mật khẩu hiện tại không lưu mật khẩu mới hoặc thu hồi token")
  void shouldPreserveAccountWhenCurrentPasswordIsIncorrect() {
    // Given
    User user = IdentityTestFixtures.activeUser();
    given(users.findByIdForUpdate(USER_ID)).willReturn(Optional.of(user));
    given(passwords.matches("old-password", user.passwordHash())).willReturn(false);

    // When / Then
    assertFailure(COMMAND, IdentityErrorCode.CURRENT_PASSWORD_INCORRECT);
    verify(passwords, never()).hash(anyString());
    verify(users, never()).updatePassword(any());
    verifyNoInteractions(resetTokens, refreshTokens);
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(
      value = User.Status.class,
      names = {"BANNED", "INACTIVE"})
  @DisplayName("Tài khoản bị khóa không được đổi mật khẩu dù biết mật khẩu cũ")
  void shouldRejectChangeWhenAccountIsLocked(User.Status status) {
    // Given
    given(users.findByIdForUpdate(USER_ID))
        .willReturn(Optional.of(IdentityTestFixtures.userWithStatus(status)));

    // When / Then
    assertFailure(COMMAND, IdentityErrorCode.ACCOUNT_LOCKED);
    verify(users, never()).updatePassword(any());
    verifyNoInteractions(passwords, resetTokens, refreshTokens);
  }

  @Test
  @DisplayName("Tài khoản không tồn tại không được đổi mật khẩu")
  void shouldRejectChangeWhenAccountIsUnavailable() {
    // Given
    given(users.findByIdForUpdate(USER_ID)).willReturn(Optional.empty());

    // When / Then
    assertFailure(COMMAND, IdentityErrorCode.ACCOUNT_UNAVAILABLE);
    verifyNoInteractions(passwords, resetTokens, refreshTokens);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidCommands")
  @DisplayName("Dữ liệu đổi mật khẩu không hợp lệ bị từ chối trước khi đọc tài khoản")
  void shouldRejectChangeWhenCommandIsInvalid(String scenario, ChangePasswordCommand command) {
    // When / Then
    assertFailure(command, IdentityErrorCode.VALIDATION_FAILED);
    verifyNoInteractions(users, passwords, resetTokens, refreshTokens);
  }

  private void assertFailure(ChangePasswordCommand command, IdentityErrorCode expected) {
    assertThatThrownBy(() -> service.execute(command))
        .isInstanceOfSatisfying(
            IdentityException.class, error -> assertThat(error.code()).isEqualTo(expected));
  }

  private static Stream<Arguments> invalidCommands() {
    return Stream.of(
        Arguments.of("Thiếu command", null),
        Arguments.of(
            "Thiếu tài khoản", new ChangePasswordCommand(null, "old-password", "new-password")),
        Arguments.of("Thiếu mật khẩu cũ", new ChangePasswordCommand(USER_ID, null, "new-password")),
        Arguments.of("Mật khẩu cũ trắng", new ChangePasswordCommand(USER_ID, " ", "new-password")),
        Arguments.of(
            "Mật khẩu cũ vượt 128 ký tự",
            new ChangePasswordCommand(USER_ID, "a".repeat(129), "new-password")),
        Arguments.of(
            "Mật khẩu mới dưới 8 ký tự",
            new ChangePasswordCommand(USER_ID, "old-password", "short")));
  }
}
