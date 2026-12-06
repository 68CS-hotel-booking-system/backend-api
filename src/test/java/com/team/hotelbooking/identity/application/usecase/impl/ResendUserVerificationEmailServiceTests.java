package com.team.hotelbooking.identity.application.usecase.impl;

import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.NOW;
import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.USER_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.team.hotelbooking.identity.application.command.ResendUserVerificationEmailCommand;
import com.team.hotelbooking.identity.application.port.OpaqueTokens;
import com.team.hotelbooking.identity.application.port.VerificationEmailQueue;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.identity.domain.model.User;
import com.team.hotelbooking.identity.domain.model.VerificationToken;
import com.team.hotelbooking.identity.domain.repository.UserRepository;
import com.team.hotelbooking.identity.domain.repository.VerificationTokenRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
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
@Tag("identity-verification")
@DisplayName("Admin gửi lại email xác minh tài khoản")
class ResendUserVerificationEmailServiceTests {
  private static final UUID ADMIN_ID = UUID.fromString("1d000000-0000-4000-8000-000000000002");
  private static final ResendUserVerificationEmailCommand COMMAND =
      new ResendUserVerificationEmailCommand(ADMIN_ID, USER_ID);
  @Mock private UserRepository users;
  @Mock private VerificationTokenRepository tokens;
  @Mock private OpaqueTokens opaqueTokens;
  @Mock private VerificationEmailQueue emails;
  private ResendUserVerificationEmailService service;

  @BeforeEach
  void setUp() {
    service =
        new ResendUserVerificationEmailService(
            users,
            tokens,
            opaqueTokens,
            emails,
            Clock.fixed(NOW, ZoneOffset.UTC),
            Duration.ofHours(24),
            Duration.ofSeconds(60));
  }

  @ParameterizedTest(name = "Đã có yêu cầu trước đó đúng 60 giây: {0}")
  @ValueSource(booleans = {false, true})
  @DisplayName("Lần đầu hoặc vừa hết cooldown được thay token cũ bằng token hash mới")
  void shouldReplaceUnusedTokensWhenCooldownAllowsResend(boolean previousRequest) {
    // Given
    givenTarget(IdentityTestFixtures.userWithStatus(User.Status.PENDING));
    given(tokens.findLatestCreatedAtByUserId(USER_ID))
        .willReturn(previousRequest ? Optional.of(NOW.minusSeconds(60)) : Optional.empty());
    given(opaqueTokens.generate())
        .willReturn(new OpaqueTokens.IssuedToken("raw-verification", "verification-hash"));

    // When
    var result = service.execute(COMMAND);

    // Then
    assertThat(result.accepted()).isTrue();
    verify(tokens).revokeAllUnusedByUserId(USER_ID, NOW);
    var replacement = ArgumentCaptor.forClass(VerificationToken.class);
    verify(tokens).add(replacement.capture());
    assertThat(replacement.getValue().userId()).isEqualTo(USER_ID);
    assertThat(replacement.getValue().tokenHash()).isEqualTo("verification-hash");
    assertThat(replacement.getValue().expiresAt()).isEqualTo(NOW.plusSeconds(86_400));
    verify(emails)
        .enqueue(USER_ID, "guest@example.com", "raw-verification", NOW.plusSeconds(86_400));
  }

  @Test
  @DisplayName("Còn một giây cooldown không thu hồi token hoặc gửi thêm email")
  void shouldPreserveCurrentTokenWhenCooldownHasNotElapsed() {
    // Given
    givenTarget(IdentityTestFixtures.userWithStatus(User.Status.PENDING));
    given(tokens.findLatestCreatedAtByUserId(USER_ID))
        .willReturn(Optional.of(NOW.minusSeconds(59)));

    // When / Then
    assertFailure(IdentityErrorCode.RATE_LIMIT_EXCEEDED);
    verify(tokens, never()).revokeAllUnusedByUserId(USER_ID, NOW);
    verifyNoInteractions(opaqueTokens, emails);
  }

  @Test
  @DisplayName("Tài khoản đã xác minh không nhận token mới")
  void shouldRejectResendWhenEmailIsAlreadyVerified() {
    // Given
    givenTarget(IdentityTestFixtures.activeUser());

    // When / Then
    assertFailure(IdentityErrorCode.EMAIL_ALREADY_VERIFIED);
    verifyNoInteractions(tokens, opaqueTokens, emails);
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(
      value = User.Status.class,
      names = {"BANNED", "INACTIVE"})
  @DisplayName("Tài khoản bị khóa không nhận email xác minh mới")
  void shouldRejectResendWhenTargetIsLocked(User.Status status) {
    // Given
    givenTarget(IdentityTestFixtures.userWithStatus(status));

    // When / Then
    assertFailure(IdentityErrorCode.ACCOUNT_LOCKED);
    verifyNoInteractions(tokens, opaqueTokens, emails);
  }

  @Test
  @DisplayName("Người gọi không có ADMIN không được gửi lại email xác minh")
  void shouldRejectResendWhenActorIsNotAdministrator() {
    // Given
    given(users.findById(ADMIN_ID))
        .willReturn(Optional.of(IdentityTestFixtures.activeUser(ADMIN_ID, Set.of("CUSTOMER"))));

    // When / Then
    assertFailure(IdentityErrorCode.ACCESS_DENIED);
    verifyNoInteractions(tokens, opaqueTokens, emails);
  }

  private void givenTarget(User target) {
    given(users.findById(ADMIN_ID))
        .willReturn(
            Optional.of(IdentityTestFixtures.activeUser(ADMIN_ID, Set.of("ADMIN", "CUSTOMER"))));
    given(users.findByIdForUpdate(USER_ID)).willReturn(Optional.of(target));
  }

  private void assertFailure(IdentityErrorCode expected) {
    assertThatThrownBy(() -> service.execute(COMMAND))
        .isInstanceOfSatisfying(
            IdentityException.class, error -> assertThat(error.code()).isEqualTo(expected));
  }
}
