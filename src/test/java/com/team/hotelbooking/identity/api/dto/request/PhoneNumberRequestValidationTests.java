package com.team.hotelbooking.identity.api.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import com.team.hotelbooking.identity.api.controller.GoogleAuthController.GoogleSignInRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayName("Validation số điện thoại tại biên HTTP")
class PhoneNumberRequestValidationTests {
  private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
  private static final Validator VALIDATOR = FACTORY.getValidator();

  @AfterAll
  static void closeValidatorFactory() {
    FACTORY.close();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("acceptedRequests")
  @DisplayName("Các request tài khoản chấp nhận số Việt Nam và số quốc tế")
  void shouldAcceptPhoneWhenNumberIsValid(String scenario, Object request) {
    // When
    var violations = VALIDATOR.validate(request);

    // Then
    assertThat(violations).isEmpty();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rejectedRequests")
  @DisplayName("Số điện thoại sai được báo tại trường phone của từng request")
  void shouldRejectPhoneWhenNumberIsInvalid(String scenario, Object request) {
    // When
    var violations = VALIDATOR.validate(request);

    // Then
    assertThat(violations)
        .isNotEmpty()
        .allSatisfy(error -> assertThat(error.getPropertyPath().toString()).isEqualTo("phone"));
  }

  @Test
  @DisplayName("Khách Google quay lại được gửi request không có số điện thoại")
  void shouldAcceptGoogleLoginWhenEnrollmentPhoneIsNotProvided() {
    // Given
    var request = new GoogleSignInRequest("credential", null);

    // When
    var violations = VALIDATOR.validate(request);

    // Then
    assertThat(violations).isEmpty();
  }

  private static Stream<Arguments> acceptedRequests() {
    return Stream.of("0912 345 678", "+12025550123")
        .flatMap(PhoneNumberRequestValidationTests::requests);
  }

  private static Stream<Arguments> rejectedRequests() {
    return Stream.of("   ", "+84", "09abc12345678", "09123456789")
        .flatMap(PhoneNumberRequestValidationTests::requests);
  }

  private static Stream<Arguments> requests(String phone) {
    return Stream.of(
        Arguments.of(
            "Đăng ký: " + phone,
            new RegisterRequest("user@example.com", "abcdefgh", "Khách thử", phone)),
        Arguments.of("Hồ sơ: " + phone, new UpdateProfileRequest("Khách thử", phone, 1L)),
        Arguments.of(
            "Tạo tài khoản: " + phone,
            new CreateAdminUserRequest(
                "Khách thử", "user@example.com", phone, List.of("CUSTOMER"))),
        Arguments.of("Google: " + phone, new GoogleSignInRequest("credential", phone)));
  }
}
