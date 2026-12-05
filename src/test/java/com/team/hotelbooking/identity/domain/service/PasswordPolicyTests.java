package com.team.hotelbooking.identity.domain.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.team.hotelbooking.identity.domain.exception.IdentityException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Chính sách mật khẩu mới dễ sử dụng")
class PasswordPolicyTests {

  @ParameterizedTest
  @ValueSource(strings = {"abcdefgh", "12345678", " pass word "})
  @DisplayName("Chấp nhận 8 ký tự mà không bắt buộc loại ký tự")
  void shouldAcceptPasswordWithoutCompositionRequirements(String password) {
    assertThatCode(() -> PasswordPolicy.validateNewPassword(password)).doesNotThrowAnyException();
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"abcdefg", "        "})
  @DisplayName("Từ chối mật khẩu thiếu, quá ngắn hoặc chỉ chứa khoảng trắng")
  void shouldRejectPasswordWhenMissingShortOrBlank(String password) {
    assertThatThrownBy(() -> PasswordPolicy.validateNewPassword(password))
        .isInstanceOf(IdentityException.class);
  }

  @Test
  @DisplayName("Giữ giới hạn tối đa 128 ký tự")
  void shouldAcceptMaximumLengthAndRejectLongerPassword() {
    assertThatCode(() -> PasswordPolicy.validateNewPassword("a".repeat(128)))
        .doesNotThrowAnyException();
    assertThatThrownBy(() -> PasswordPolicy.validateNewPassword("a".repeat(129)))
        .isInstanceOf(IdentityException.class);
  }
}
