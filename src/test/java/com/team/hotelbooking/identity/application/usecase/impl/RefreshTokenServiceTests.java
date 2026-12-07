package com.team.hotelbooking.identity.application.usecase.impl;

import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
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
import com.team.hotelbooking.identity.domain.repository.RefreshTokenRepository;
import com.team.hotelbooking.identity.domain.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@Tag("auth-session")
@DisplayName("Xoay refresh token và phát hiện token bị sử dụng lại")
class RefreshTokenServiceTests {
  private static final UUID TOKEN_ID = UUID.fromString("1d000000-0000-4000-8000-000000000002");
  private static final UUID FAMILY_ID = UUID.fromString("1d000000-0000-4000-8000-000000000003");
  @Mock private UserRepository users;
  @Mock private RefreshTokenRepository refreshTokens;
  @Mock private OpaqueTokens opaqueTokens;
  @Mock private AccessTokens accessTokens;
  private RefreshTokenService service;

  @BeforeEach
  void setUp() {
    service =
        new RefreshTokenService(
            users, refreshTokens, opaqueTokens, accessTokens, Clock.fixed(NOW, ZoneOffset.UTC));
  }

  @ParameterizedTest(name = "Ghi nhớ đăng nhập = {0}")
  @ValueSource(booleans = {false, true})
  @DisplayName("Xoay token giữ nguyên family, hạn phiên và lựa chọn ghi nhớ")
  void shouldRotateTokenWithoutExtendingSessionWhenRefreshIsValid(boolean rememberMe) {
    // Given
    User user = IdentityTestFixtures.activeUser();
    RefreshToken current = token(false, NOW.plusSeconds(3600), rememberMe);
    givenStoredToken(user, current);
    given(accessTokens.issue(user, NOW))
        .willReturn(new AccessTokens.IssuedToken("new-access", NOW.plusSeconds(900)));
    given(opaqueTokens.generate())
        .willReturn(new OpaqueTokens.IssuedToken("next-raw-refresh", "next-refresh-hash"));

    // When
    var result = service.execute("current-raw-refresh");

    // Then
    var next = ArgumentCaptor.forClass(RefreshToken.class);
    verify(refreshTokens).revokeById(TOKEN_ID);
    verify(refreshTokens).add(next.capture());
    assertThat(next.getValue().familyId()).isEqualTo(FAMILY_ID);
    assertThat(next.getValue().userId()).isEqualTo(user.id());
    assertThat(next.getValue().tokenHash()).isEqualTo("next-refresh-hash");
    assertThat(next.getValue().expiresAt()).isEqualTo(current.expiresAt());
    assertThat(next.getValue().rememberMe()).isEqualTo(rememberMe);
    assertThat(next.getValue().revoked()).isFalse();
    assertThat(result.refreshToken()).isEqualTo("next-raw-refresh");
    assertThat(result.accessToken()).isEqualTo("new-access");
    assertThat(result.refreshExpiresAt()).isEqualTo(current.expiresAt());
    assertThat(result.rememberMe()).isEqualTo(rememberMe);
  }

  @Test
  @DisplayName("Token đã thu hồi bị dùng lại làm thu hồi toàn bộ family")
  void shouldRevokeFamilyWhenRefreshTokenIsReused() {
    // Given
    givenStoredToken(IdentityTestFixtures.activeUser(), token(true, NOW.plusSeconds(3600), false));

    // When / Then
    assertThatThrownBy(() -> service.execute("current-raw-refresh"))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.REFRESH_TOKEN_REUSED));
    verify(refreshTokens).revokeFamily(FAMILY_ID);
    verify(refreshTokens, never()).add(any());
    verifyNoInteractions(accessTokens);
  }

  @ParameterizedTest(name = "Hạn token cách hiện tại {0} giây")
  @ValueSource(longs = {-1, 0})
  @DisplayName("Token hết hạn ngay tại thời điểm bằng hạn, không tạo token thay thế")
  void shouldRejectRefreshWhenTokenHasReachedExpiry(long secondsFromNow) {
    // Given
    givenStoredToken(
        IdentityTestFixtures.activeUser(), token(false, NOW.plusSeconds(secondsFromNow), false));

    // When / Then
    assertThatThrownBy(() -> service.execute("current-raw-refresh"))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.INVALID_REFRESH_TOKEN));
    verify(refreshTokens, never()).add(any());
    verify(refreshTokens, never()).revokeById(any());
    verifyNoInteractions(accessTokens);
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" "})
  @DisplayName("Từ chối refresh token thiếu trước khi truy cập DB")
  void shouldRejectRefreshWhenRawTokenIsMissing(String rawToken) {
    // When / Then
    assertThatThrownBy(() -> service.execute(rawToken))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.INVALID_REFRESH_TOKEN));
    verifyNoInteractions(users, refreshTokens, opaqueTokens, accessTokens);
  }

  @Test
  @DisplayName("Không làm mới phiên cho tài khoản đã bị khóa")
  void shouldRejectRefreshWhenAccountHasBeenBanned() {
    // Given
    givenStoredToken(
        IdentityTestFixtures.userWithStatus(User.Status.BANNED),
        token(false, NOW.plusSeconds(3600), false));

    // When / Then
    assertThatThrownBy(() -> service.execute("current-raw-refresh"))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.ACCOUNT_LOCKED));
    verify(refreshTokens, never()).add(any());
    verifyNoInteractions(accessTokens);
  }

  private void givenStoredToken(User user, RefreshToken token) {
    given(opaqueTokens.hash("current-raw-refresh")).willReturn("current-refresh-hash");
    given(refreshTokens.findUserIdByTokenHash("current-refresh-hash"))
        .willReturn(Optional.of(user.id()));
    given(users.findByIdForUpdate(user.id())).willReturn(Optional.of(user));
    given(refreshTokens.findByTokenHashForUpdate("current-refresh-hash"))
        .willReturn(Optional.of(token));
  }

  private RefreshToken token(boolean revoked, Instant expiresAt, boolean rememberMe) {
    return new RefreshToken(
        TOKEN_ID,
        IdentityTestFixtures.USER_ID,
        FAMILY_ID,
        "current-refresh-hash",
        expiresAt,
        revoked,
        rememberMe);
  }
}
