package com.team.hotelbooking.identity.application.usecase.impl;

import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.NOW;
import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.USER_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.team.hotelbooking.identity.application.port.AccessTokens;
import com.team.hotelbooking.identity.application.port.OpaqueTokens;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.identity.domain.model.RefreshToken;
import com.team.hotelbooking.identity.domain.model.User;
import com.team.hotelbooking.identity.domain.model.VerificationToken;
import com.team.hotelbooking.identity.domain.repository.RefreshTokenRepository;
import com.team.hotelbooking.identity.domain.repository.UserRepository;
import com.team.hotelbooking.identity.domain.repository.VerificationTokenRepository;
import java.time.Clock;
import java.time.Duration;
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
@Tag("UC-004")
@DisplayName("Xác minh email và cấp phiên cho tài khoản mới")
class VerifyEmailServiceTests {
  private static final String RAW = "v".repeat(43);
  private static final UUID TOKEN_ID = UUID.fromString("1d000000-0000-4000-8000-000000000005");
  @Mock private UserRepository users;
  @Mock private VerificationTokenRepository tokens;
  @Mock private OpaqueTokens opaqueTokens;
  @Mock private AccessTokens accessTokens;
  @Mock private RefreshTokenRepository refreshTokens;
  private VerifyEmailService service;

  @BeforeEach
  void setUp() {
    service =
        new VerifyEmailService(
            users,
            tokens,
            opaqueTokens,
            Clock.fixed(NOW, ZoneOffset.UTC),
            accessTokens,
            refreshTokens,
            Duration.ofDays(7));
  }

  @Test
  @DisplayName("Token hợp lệ kích hoạt tài khoản, tiêu thụ token và cấp phiên chỉ lưu refresh hash")
  void shouldActivateAccountAndIssueSessionWhenTokenIsValid() {
    // Given
    givenToken(token(USER_ID, NOW.plusSeconds(60), null, null));
    given(accessTokens.issue(any(User.class), eq(NOW)))
        .willReturn(new AccessTokens.IssuedToken("access-token", NOW.plusSeconds(900)));
    given(opaqueTokens.generate())
        .willReturn(new OpaqueTokens.IssuedToken("raw-refresh", "refresh-hash"));

    // When
    var result = service.execute(RAW);

    // Then
    var user = ArgumentCaptor.forClass(User.class);
    verify(users).updateVerification(user.capture());
    assertThat(user.getValue().status()).isEqualTo(User.Status.ACTIVE);
    assertThat(user.getValue().emailVerifiedAt()).isEqualTo(NOW);
    var consumed = ArgumentCaptor.forClass(VerificationToken.class);
    verify(tokens).markUsed(consumed.capture());
    assertThat(consumed.getValue().usedAt()).isEqualTo(NOW);
    var refresh = ArgumentCaptor.forClass(RefreshToken.class);
    verify(refreshTokens).add(refresh.capture());
    assertThat(refresh.getValue().userId()).isEqualTo(USER_ID);
    assertThat(refresh.getValue().tokenHash()).isEqualTo("refresh-hash");
    assertThat(refresh.getValue().expiresAt()).isEqualTo(NOW.plusSeconds(604_800));
    assertThat(result.accepted()).isTrue();
    assertThat(result.session().accessToken()).isEqualTo("access-token");
    assertThat(result.session().refreshToken()).isEqualTo("raw-refresh");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("unusableTokens")
  @DisplayName("Token hết hạn, đã dùng, bị thu hồi hoặc sai chủ không kích hoạt tài khoản")
  void shouldPreserveAccountWhenTokenIsUnusable(
      String scenario, VerificationToken token, IdentityErrorCode expected) {
    // Given
    givenToken(token);

    // When / Then
    assertThatThrownBy(() -> service.execute(RAW))
        .isInstanceOfSatisfying(
            IdentityException.class, error -> assertThat(error.code()).isEqualTo(expected));
    verify(users, never()).updateVerification(any());
    verify(tokens, never()).markUsed(any());
    verifyNoInteractions(accessTokens, refreshTokens);
  }

  @Test
  @DisplayName("Token không có trong hệ thống không tạo phiên hoặc thay đổi tài khoản")
  void shouldRejectVerificationWhenTokenDoesNotExist() {
    // Given
    given(opaqueTokens.hash(RAW)).willReturn("verification-hash");
    given(tokens.findUserIdByTokenHash("verification-hash")).willReturn(Optional.empty());

    // When / Then
    assertThatThrownBy(() -> service.execute(RAW))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.TOKEN_INVALID));
    verifyNoInteractions(users, accessTokens, refreshTokens);
  }

  private void givenToken(VerificationToken token) {
    given(opaqueTokens.hash(RAW)).willReturn("verification-hash");
    given(tokens.findUserIdByTokenHash("verification-hash")).willReturn(Optional.of(USER_ID));
    given(users.findByIdForUpdate(USER_ID))
        .willReturn(Optional.of(IdentityTestFixtures.userWithStatus(User.Status.PENDING)));
    given(tokens.findByHashForUpdate("verification-hash")).willReturn(Optional.of(token));
  }

  private static Stream<Arguments> unusableTokens() {
    return Stream.of(
        Arguments.of(
            "Đúng thời điểm hết hạn",
            token(USER_ID, NOW, null, null),
            IdentityErrorCode.TOKEN_EXPIRED),
        Arguments.of(
            "Đã dùng",
            token(USER_ID, NOW.plusSeconds(60), NOW.minusSeconds(1), null),
            IdentityErrorCode.TOKEN_ALREADY_USED),
        Arguments.of(
            "Đã thu hồi",
            token(USER_ID, NOW.plusSeconds(60), null, NOW.minusSeconds(1)),
            IdentityErrorCode.TOKEN_INVALID),
        Arguments.of(
            "Sai chủ sở hữu",
            token(
                UUID.fromString("1d000000-0000-4000-8000-000000000099"),
                NOW.plusSeconds(60),
                null,
                null),
            IdentityErrorCode.TOKEN_INVALID));
  }

  private static VerificationToken token(
      UUID owner, Instant expiry, Instant usedAt, Instant revokedAt) {
    return new VerificationToken(
        TOKEN_ID, owner, "verification-hash", expiry, NOW.minusSeconds(60), usedAt, revokedAt);
  }
}
