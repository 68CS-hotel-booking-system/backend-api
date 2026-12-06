package com.team.hotelbooking.identity.application.usecase.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.team.hotelbooking.identity.application.port.OpaqueTokens;
import com.team.hotelbooking.identity.application.port.PasswordHasher;
import com.team.hotelbooking.identity.application.usecase.impl.GoogleAccountService.VerifiedAccount;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.identity.domain.model.User;
import com.team.hotelbooking.identity.domain.repository.GoogleIdentityRepository;
import com.team.hotelbooking.identity.domain.repository.UserRepository;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@Tag("UC-005")
@DisplayName("Tạo hoặc tìm tài khoản từ danh tính Google đã xác minh")
class GoogleAccountServiceTests {
  private static final VerifiedAccount GOOGLE =
      new VerifiedAccount("google-subject", "guest@gmail.com", "Khách thử", true);

  @Mock private GoogleIdentityRepository identities;
  @Mock private UserRepository users;
  @Mock private OpaqueTokens tokens;
  @Mock private PasswordHasher passwords;
  @Mock private LoginSessionIssuer sessions;
  private GoogleAccountService service;

  @BeforeEach
  void setUp() {
    service =
        new GoogleAccountService(
            identities,
            users,
            tokens,
            passwords,
            sessions,
            Clock.fixed(IdentityTestFixtures.NOW, ZoneOffset.UTC));
  }

  @Test
  @DisplayName("Yêu cầu bổ sung số điện thoại trước khi tạo tài khoản Google mới")
  void shouldRejectEnrollmentWhenPhoneIsMissing() {
    // When / Then
    assertThatThrownBy(() -> service.signIn(GOOGLE, null))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.GOOGLE_PHONE_REQUIRED));
    verify(users, never()).add(any());
    verifyNoInteractions(sessions, tokens, passwords);
  }

  @Test
  @DisplayName("Tạo khách hàng đã xác minh với số điện thoại chuẩn hóa và liên kết Google")
  void shouldCreateVerifiedCustomerWhenEnrollmentIsValid() {
    // Given
    given(tokens.generate())
        .willReturn(new OpaqueTokens.IssuedToken("random-secret", "token-hash"));
    given(passwords.hash("random-secret")).willReturn("unusable-password-hash");
    given(users.add(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));
    given(identities.add(eq(GOOGLE.subject()), any(UUID.class))).willReturn(true);

    // When
    service.signIn(GOOGLE, "0912 345 678");

    // Then
    ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
    verify(users).add(saved.capture());
    User user = saved.getValue();
    assertThat(user.phone()).isEqualTo("+84912345678");
    assertThat(user.status()).isEqualTo(User.Status.ACTIVE);
    assertThat(user.emailVerifiedAt()).isEqualTo(IdentityTestFixtures.NOW);
    assertThat(user.roles()).containsExactly("CUSTOMER");
    assertThat(user.passwordHash()).isEqualTo("unusable-password-hash");
    verify(identities).add(GOOGLE.subject(), user.id());
    verify(sessions).issue(user, false);
  }

  @Test
  @DisplayName("Không tự liên kết Google vào tài khoản đã dùng cùng email")
  void shouldRejectEnrollmentWhenEmailAlreadyBelongsToAnotherAccount() {
    // Given
    given(users.existsByEmail(GOOGLE.email())).willReturn(true);

    // When / Then
    assertThatThrownBy(() -> service.signIn(GOOGLE, "0912345678"))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.EMAIL_ALREADY_USED));
    verifyNoInteractions(sessions, tokens, passwords);
  }

  @Test
  @DisplayName("Từ chối địa chỉ email mà Google không có quyền xác nhận")
  void shouldRejectEnrollmentWhenGoogleIsNotAuthoritativeForEmail() {
    // Given
    var externalAccount = new VerifiedAccount("subject", "guest@example.com", "Khách thử", false);

    // When / Then
    assertThatThrownBy(() -> service.signIn(externalAccount, "0912345678"))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.VALIDATION_FAILED));
    verifyNoInteractions(sessions, tokens, passwords);
  }

  @Test
  @DisplayName("Tìm khách quay lại bằng Google subject thay vì tạo tài khoản mới")
  void shouldReuseLinkedAccountWhenGoogleSubjectAlreadyExists() {
    // Given
    User saved = IdentityTestFixtures.activeUser();
    given(identities.findUserId(GOOGLE.subject())).willReturn(Optional.of(saved.id()));
    given(users.findByIdForUpdate(saved.id())).willReturn(Optional.of(saved));

    // When
    service.signIn(GOOGLE, null);

    // Then
    verify(sessions).issue(saved, false);
    verify(users, never()).add(any());
    verifyNoInteractions(tokens, passwords);
  }
}
