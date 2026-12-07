package com.team.hotelbooking.identity.application.usecase.impl;

import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.team.hotelbooking.identity.application.command.RegisterCommand;
import com.team.hotelbooking.identity.application.port.OpaqueTokens;
import com.team.hotelbooking.identity.application.port.PasswordHasher;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@Tag("UC-003")
@DisplayName("Đăng ký tài khoản chờ xác minh email")
class RegisterServiceTests {
  private static final RegisterCommand COMMAND =
      new RegisterCommand(" GUEST@example.com ", "old-password", "  Khách mới  ", "0912345678");
  @Mock private UserRepository users;
  @Mock private VerificationTokenRepository tokens;
  @Mock private PasswordHasher passwords;
  @Mock private OpaqueTokens opaqueTokens;
  @Mock private VerificationEmailQueue emails;
  private RegisterService service;

  @BeforeEach
  void setUp() {
    service =
        new RegisterService(
            users,
            tokens,
            passwords,
            opaqueTokens,
            emails,
            Clock.fixed(NOW, ZoneOffset.UTC),
            Duration.ofHours(24));
  }

  @Test
  @DisplayName("Đăng ký chuẩn hóa thông tin, lưu hash và CUSTOMER, gửi raw token có hạn")
  void shouldCreatePendingCustomerWhenRegistrationIsValid() {
    // Given
    given(passwords.hash("old-password")).willReturn("password-hash");
    given(users.add(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));
    given(opaqueTokens.generate())
        .willReturn(new OpaqueTokens.IssuedToken("raw-verification", "verification-hash"));

    // When
    var result = service.execute(COMMAND);

    // Then
    var saved = ArgumentCaptor.forClass(User.class);
    verify(users).add(saved.capture());
    assertThat(saved.getValue().email()).isEqualTo("guest@example.com");
    assertThat(saved.getValue().phone()).isEqualTo("+84912345678");
    assertThat(saved.getValue().fullName()).isEqualTo("Khách mới");
    assertThat(saved.getValue().passwordHash()).isEqualTo("password-hash");
    assertThat(saved.getValue().roles()).containsExactly("CUSTOMER");
    assertThat(saved.getValue().status()).isEqualTo(User.Status.PENDING);
    assertThat(saved.getValue().emailVerifiedAt()).isNull();
    var verification = ArgumentCaptor.forClass(VerificationToken.class);
    verify(tokens).add(verification.capture());
    assertThat(verification.getValue().userId()).isEqualTo(saved.getValue().id());
    assertThat(verification.getValue().tokenHash()).isEqualTo("verification-hash");
    assertThat(verification.getValue().expiresAt()).isEqualTo(NOW.plusSeconds(86_400));
    verify(emails)
        .enqueue(
            saved.getValue().id(),
            "guest@example.com",
            "raw-verification",
            NOW.plusSeconds(86_400));
    assertThat(result.status()).isEqualTo("pending");
  }

  @ParameterizedTest(name = "Trùng email: {0}")
  @ValueSource(booleans = {true, false})
  @DisplayName("Email hoặc điện thoại đã dùng không được tạo tài khoản và token mới")
  void shouldRejectRegistrationWhenIdentifierAlreadyExists(boolean duplicateEmail) {
    // Given
    if (duplicateEmail) {
      given(users.existsByEmail("guest@example.com")).willReturn(true);
    } else {
      given(users.existsByPhone("+84912345678")).willReturn(true);
    }

    // When / Then
    assertThatThrownBy(() -> service.execute(COMMAND))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error ->
                assertThat(error.code())
                    .isEqualTo(
                        duplicateEmail
                            ? IdentityErrorCode.EMAIL_ALREADY_USED
                            : IdentityErrorCode.PHONE_ALREADY_USED));
    verifyNoInteractions(passwords, tokens, opaqueTokens, emails);
  }

  @Test
  @DisplayName("Mật khẩu không đạt chính sách bị từ chối trước khi đọc hoặc ghi tài khoản")
  void shouldRejectRegistrationWhenPasswordViolatesPolicy() {
    // When / Then
    assertThatThrownBy(
            () ->
                service.execute(
                    new RegisterCommand("guest@example.com", "short", "Khách", "0912345678")))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.VALIDATION_FAILED));
    verifyNoInteractions(users, passwords, tokens, opaqueTokens, emails);
  }
}
