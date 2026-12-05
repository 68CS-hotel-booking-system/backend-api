package com.team.hotelbooking.identity.api.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("HTTP đồng bộ chính sách mật khẩu cho đăng ký, đổi và đặt lại")
class PasswordRequestValidationTests {

  private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
  private static final Validator VALIDATOR = FACTORY.getValidator();

  @AfterAll
  static void closeValidatorFactory() {
    FACTORY.close();
  }

  @ParameterizedTest
  @ValueSource(strings = {"abcdefgh", "12345678", " pass word "})
  @DisplayName("Cả ba request chấp nhận mật khẩu ngắn hơn rule cũ")
  void shouldAcceptEightCharacterPasswordsAcrossAllWorkflows(String password) {
    for (Object request : requests(password)) {
      assertThat(VALIDATOR.validate(request)).isEmpty();
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"abcdefg", "        "})
  @DisplayName("Cả ba request từ chối mật khẩu quá ngắn hoặc chỉ chứa khoảng trắng")
  void shouldRejectShortOrBlankPasswordAcrossAllWorkflows(String password) {
    for (Object request : requests(password)) {
      assertThat(VALIDATOR.validate(request)).isNotEmpty();
    }
  }

  @Test
  @DisplayName("Cả ba request giữ giới hạn tối đa 128 ký tự")
  void shouldKeepMaximumLengthAcrossAllWorkflows() {
    for (Object request : requests("a".repeat(128))) {
      assertThat(VALIDATOR.validate(request)).isEmpty();
    }
    for (Object request : requests("a".repeat(129))) {
      assertThat(VALIDATOR.validate(request)).isNotEmpty();
    }
  }

  @Test
  @DisplayName("Đăng nhập vẫn nhận mật khẩu hiện tại ngắn hơn 8 ký tự")
  void shouldKeepLoginCompatibleWithExistingPasswords() {
    assertThat(VALIDATOR.validate(new LoginRequest("user@example.com", "old"))).isEmpty();
  }

  private static List<Object> requests(String password) {
    return List.of(
        new RegisterRequest("user@example.com", password, "Test User", "0901234567"),
        new ChangePasswordRequest("old", password),
        new ResetPasswordRequest("reset-token", password));
  }
}
