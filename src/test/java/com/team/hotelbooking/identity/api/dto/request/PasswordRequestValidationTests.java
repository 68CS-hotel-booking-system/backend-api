package com.team.hotelbooking.identity.api.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayName("Validation mật khẩu tại biên HTTP")
class PasswordRequestValidationTests {
  private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
  private static final Validator VALIDATOR = FACTORY.getValidator();

  @AfterAll
  static void closeValidatorFactory() {
    FACTORY.close();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("acceptedRequests")
  @DisplayName("Đăng ký, đổi và đặt lại mật khẩu chấp nhận hai biên 8 và 128 ký tự")
  void shouldAcceptNewPasswordWhenLengthIsWithinBoundaries(
      String scenario, Object request, String passwordField) {
    // When
    var violations = VALIDATOR.validate(request);

    // Then
    assertThat(violations).isEmpty();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rejectedRequests")
  @DisplayName("Mật khẩu sai được gắn lỗi đúng trường của từng request")
  void shouldRejectNewPasswordWhenMissingBlankOrOutsideBoundaries(
      String scenario, Object request, String passwordField) {
    // When
    var violations = VALIDATOR.validate(request);

    // Then
    assertThat(violations)
        .isNotEmpty()
        .allSatisfy(
            error -> assertThat(error.getPropertyPath().toString()).isEqualTo(passwordField));
  }

  @Test
  @DisplayName("Đăng nhập vẫn cho phép mật khẩu cũ ngắn hơn chính sách mật khẩu mới")
  void shouldAcceptLoginWhenExistingPasswordIsShorterThanEightCharacters() {
    // Given
    var request = new LoginRequest("user@example.com", "old");

    // When
    var violations = VALIDATOR.validate(request);

    // Then
    assertThat(violations).isEmpty();
  }

  private static Stream<Arguments> acceptedRequests() {
    return Stream.concat(
        requests("a".repeat(8), "8 ký tự"), requests("a".repeat(128), "128 ký tự"));
  }

  private static Stream<Arguments> rejectedRequests() {
    return Stream.of(
            requests(null, "thiếu mật khẩu"),
            requests("        ", "chỉ khoảng trắng"),
            requests("a".repeat(7), "7 ký tự"),
            requests("a".repeat(129), "129 ký tự"))
        .flatMap(stream -> stream);
  }

  private static Stream<Arguments> requests(String password, String scenario) {
    return Stream.of(
        Arguments.of(
            "Đăng ký: " + scenario,
            new RegisterRequest("user@example.com", password, "Khách thử", "0912345678"),
            "password"),
        Arguments.of(
            "Đổi mật khẩu: " + scenario,
            new ChangePasswordRequest("old-password", password),
            "newPassword"),
        Arguments.of(
            "Đặt lại mật khẩu: " + scenario,
            new ResetPasswordRequest("reset-token", password),
            "newPassword"));
  }
}
