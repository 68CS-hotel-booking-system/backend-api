package com.team.hotelbooking.identity.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Chính sách mật khẩu mới dễ sử dụng")
class PasswordPolicyTests {

  @ParameterizedTest
  @ValueSource(ints = {8, 128})
  @DisplayName("Chấp nhận mật khẩu tại hai biên 8 và 128 ký tự")
  void shouldAcceptPasswordWhenLengthIsWithinBoundaries(int length) {
    // Given
    String password = "a".repeat(length);

    // When / Then
    assertThatCode(() -> PasswordPolicy.validateNewPassword(password)).doesNotThrowAnyException();
  }

  @ParameterizedTest
  @ValueSource(strings = {"12345678", " pass word "})
  @DisplayName("Không bắt buộc mật khẩu có đủ nhóm ký tự")
  void shouldAcceptPasswordWhenItHasNoMixedCharacterTypes(String password) {
    // When / Then
    assertThatCode(() -> PasswordPolicy.validateNewPassword(password)).doesNotThrowAnyException();
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"        "})
  @DisplayName("Từ chối mật khẩu thiếu hoặc chỉ chứa khoảng trắng")
  void shouldRejectPasswordWhenMissingOrBlank(String password) {
    // When / Then
    assertThatThrownBy(() -> PasswordPolicy.validateNewPassword(password))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.VALIDATION_FAILED));
  }

  @ParameterizedTest
  @ValueSource(ints = {7, 129})
  @DisplayName("Từ chối mật khẩu ngay ngoài hai biên độ dài")
  void shouldRejectPasswordWhenLengthIsOutsideBoundaries(int length) {
    // Given
    String password = "a".repeat(length);

    // When / Then
    assertThatThrownBy(() -> PasswordPolicy.validateNewPassword(password))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.VALIDATION_FAILED));
  }
}
