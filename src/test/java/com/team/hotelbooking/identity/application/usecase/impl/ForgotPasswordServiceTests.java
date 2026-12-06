package com.team.hotelbooking.identity.application.usecase.impl;

import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.team.hotelbooking.identity.application.port.OpaqueTokens;
import com.team.hotelbooking.identity.application.port.PasswordResetEmailQueue;
import com.team.hotelbooking.identity.domain.model.PasswordResetToken;
import com.team.hotelbooking.identity.domain.model.User;
import com.team.hotelbooking.identity.domain.repository.PasswordResetTokenRepository;
import com.team.hotelbooking.identity.domain.repository.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@Tag("UC-002")
@DisplayName("Yêu cầu đặt lại mật khẩu không tiết lộ tình trạng tài khoản")
class ForgotPasswordServiceTests {
  @Mock private UserRepository users;
  @Mock private PasswordResetTokenRepository resetTokens;
  @Mock private OpaqueTokens opaqueTokens;
  @Mock private PasswordResetEmailQueue emails;
  private ForgotPasswordService service;

  @BeforeEach
  void setUp() {
    service =
        new ForgotPasswordService(
            users,
            resetTokens,
            opaqueTokens,
            emails,
            Clock.fixed(NOW, ZoneOffset.UTC),
            Duration.ofMinutes(30),
            Duration.ofSeconds(60));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("unavailableAccounts")
  @DisplayName("Email không tồn tại hoặc tài khoản bị khóa vẫn nhận accepted, không gửi email")
  void shouldReturnNeutralAcceptanceWhenAccountCannotReceiveReset(String scenario, User user) {
    // Given
    given(users.findByEmail("guest@example.com")).willReturn(Optional.ofNullable(user));
    if (user != null) {
      given(users.findByIdForUpdate(user.id())).willReturn(Optional.of(user));
    }

    // When
    var result = service.execute(" GUEST@example.com ");

    // Then
    assertThat(result.accepted()).isTrue();
    verifyNoInteractions(resetTokens, opaqueTokens, emails);
  }

  @Test
  @DisplayName("Trong 60 giây cooldown vẫn trả accepted nhưng không gửi thêm email")
  void shouldSkipNewEmailWhenPreviousRequestIsStillInCooldown() {
    // Given
    User user = givenEligibleAccount();
    given(resetTokens.findLatestCreatedAtByUserId(user.id()))
        .willReturn(Optional.of(NOW.minusSeconds(59)));

    // When
    var result = service.execute(user.email());

    // Then
    assertThat(result.accepted()).isTrue();
    verifyNoInteractions(opaqueTokens, emails);
    verify(resetTokens, never()).add(any());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("eligibleResetRequests")
  @DisplayName("Lần yêu cầu đầu hoặc vừa hết cooldown lưu hash token và gửi email có hạn")
  void shouldQueueNewResetLinkWhenAccountIsEligible(String scenario, Instant latestCreatedAt) {
    // Given
    User user = givenEligibleAccount();
    given(resetTokens.findLatestCreatedAtByUserId(user.id()))
        .willReturn(Optional.ofNullable(latestCreatedAt));
    given(opaqueTokens.generate())
        .willReturn(new OpaqueTokens.IssuedToken("raw-reset", "reset-hash"));

    // When
    var result = service.execute(user.email());

    // Then
    assertThat(result.accepted()).isTrue();
    var stored = ArgumentCaptor.forClass(PasswordResetToken.class);
    verify(resetTokens).add(stored.capture());
    assertThat(stored.getValue().userId()).isEqualTo(user.id());
    assertThat(stored.getValue().tokenHash()).isEqualTo("reset-hash");
    assertThat(stored.getValue().expiresAt()).isEqualTo(NOW.plusSeconds(1800));
    verify(emails).enqueue(user.id(), user.email(), "raw-reset", NOW.plusSeconds(1800));
  }

  private User givenEligibleAccount() {
    User user = IdentityTestFixtures.activeUser();
    given(users.findByEmail(user.email())).willReturn(Optional.of(user));
    given(users.findByIdForUpdate(user.id())).willReturn(Optional.of(user));
    return user;
  }

  private static Stream<Arguments> eligibleResetRequests() {
    return Stream.of(
        Arguments.of("Chưa từng gửi", null),
        Arguments.of("Đúng giây thứ 60", NOW.minusSeconds(60)));
  }

  private static Stream<Arguments> unavailableAccounts() {
    return Stream.of(
        Arguments.of("Email không tồn tại", null),
        Arguments.of("Tài khoản bị cấm", IdentityTestFixtures.userWithStatus(User.Status.BANNED)),
        Arguments.of(
            "Tài khoản không hoạt động",
            IdentityTestFixtures.userWithStatus(User.Status.INACTIVE)));
  }
}
