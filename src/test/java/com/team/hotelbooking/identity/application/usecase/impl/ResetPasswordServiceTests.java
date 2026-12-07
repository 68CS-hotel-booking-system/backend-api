package com.team.hotelbooking.identity.application.usecase.impl;

import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.team.hotelbooking.identity.application.command.ResetPasswordCommand;
import com.team.hotelbooking.identity.application.port.OpaqueTokens;
import com.team.hotelbooking.identity.application.port.PasswordHasher;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.identity.domain.model.PasswordResetToken;
import com.team.hotelbooking.identity.domain.model.User;
import com.team.hotelbooking.identity.domain.repository.PasswordResetTokenRepository;
import com.team.hotelbooking.identity.domain.repository.RefreshTokenRepository;
import com.team.hotelbooking.identity.domain.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@Tag("UC-002")
@DisplayName("Đặt lại mật khẩu và thu hồi quyền dùng phiên cũ")
class ResetPasswordServiceTests {
  private static final UUID RESET_ID = UUID.fromString("1d000000-0000-4000-8000-000000000004");
  private static final String RAW_TOKEN = "a".repeat(43);
  private static final ResetPasswordCommand COMMAND =
      new ResetPasswordCommand(RAW_TOKEN, "new-password");
  @Mock private UserRepository users;
  @Mock private PasswordResetTokenRepository resetTokens;
  @Mock private RefreshTokenRepository refreshTokens;
  @Mock private OpaqueTokens opaqueTokens;
  @Mock private PasswordHasher passwords;
  private ResetPasswordService service;

  @BeforeEach
  void setUp() {
    service =
        new ResetPasswordService(
            users,
            resetTokens,
            refreshTokens,
            opaqueTokens,
            passwords,
            Clock.fixed(NOW, ZoneOffset.UTC));
  }

  @Test
  @DisplayName("Đổi hash mật khẩu, tăng authVersion và thu hồi phiên khi token hợp lệ")
  void shouldInvalidateOldSessionsWhenPasswordIsReset() {
    // Given
    User user = IdentityTestFixtures.activeUser();
    givenToken(user, token(NOW.plusSeconds(60), null, false));
    given(passwords.hash("new-password")).willReturn("new-password-hash");

    // When
    var result = service.execute(COMMAND);

    // Then
    var updated = ArgumentCaptor.forClass(User.class);
    verify(users).updatePassword(updated.capture());
    assertThat(updated.getValue().passwordHash()).isEqualTo("new-password-hash");
    assertThat(updated.getValue().authVersion()).isEqualTo(user.authVersion() + 1);
    assertThat(updated.getValue().email()).isEqualTo(user.email());
    var consumed = ArgumentCaptor.forClass(PasswordResetToken.class);
    verify(resetTokens).markUsed(consumed.capture());
    assertThat(consumed.getValue().usedAt()).isEqualTo(NOW);
    verify(resetTokens).revokeOtherUnusedByUserId(user.id(), RESET_ID);
    verify(refreshTokens).revokeAllByUserId(user.id());
    assertThat(result.reset()).isTrue();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("unusableTokens")
  @DisplayName("Token đã dùng, bị thu hồi hoặc hết hạn không thay đổi mật khẩu")
  void shouldPreservePasswordWhenResetTokenIsUnusable(
      String scenario, PasswordResetToken token, IdentityErrorCode expected) {
    // Given
    givenToken(IdentityTestFixtures.activeUser(), token);

    // When / Then
    assertThatThrownBy(() -> service.execute(COMMAND))
        .isInstanceOfSatisfying(
            IdentityException.class, error -> assertThat(error.code()).isEqualTo(expected));
    verify(users, never()).updatePassword(any());
    verify(resetTokens, never()).markUsed(any());
    verifyNoInteractions(passwords, refreshTokens);
  }

  private void givenToken(User user, PasswordResetToken token) {
    given(opaqueTokens.hash(RAW_TOKEN)).willReturn("reset-hash");
    given(resetTokens.findUserIdByTokenHash("reset-hash")).willReturn(Optional.of(user.id()));
    given(users.findByIdForUpdate(user.id())).willReturn(Optional.of(user));
    given(resetTokens.findByTokenHashForUpdate("reset-hash")).willReturn(Optional.of(token));
  }

  private static Stream<Arguments> unusableTokens() {
    return Stream.of(
        Arguments.of(
            "Đã sử dụng",
            token(NOW.plusSeconds(60), NOW.minusSeconds(1), false),
            IdentityErrorCode.TOKEN_ALREADY_USED),
        Arguments.of(
            "Đã thu hồi", token(NOW.plusSeconds(60), null, true), IdentityErrorCode.TOKEN_INVALID),
        Arguments.of(
            "Đúng thời điểm hết hạn", token(NOW, null, false), IdentityErrorCode.TOKEN_EXPIRED),
        Arguments.of(
            "Đã quá hạn",
            token(NOW.minusSeconds(1), null, false),
            IdentityErrorCode.TOKEN_EXPIRED));
  }

  private static PasswordResetToken token(Instant expiresAt, Instant usedAt, boolean revoked) {
    return new PasswordResetToken(
        RESET_ID,
        IdentityTestFixtures.USER_ID,
        "reset-hash",
        expiresAt,
        NOW.minusSeconds(60),
        usedAt,
        revoked);
  }
}
