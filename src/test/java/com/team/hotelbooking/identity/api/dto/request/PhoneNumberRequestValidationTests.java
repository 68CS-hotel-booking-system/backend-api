package com.team.hotelbooking.identity.api.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import com.team.hotelbooking.identity.api.controller.GoogleAuthController.GoogleSignInRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Kiểm tra số điện thoại ngay tại HTTP cho các luồng tài khoản")
class PhoneNumberRequestValidationTests {
  private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
  private static final Validator VALIDATOR = FACTORY.getValidator();

  @AfterAll
  static void closeValidatorFactory() {
    FACTORY.close();
  }

  @ParameterizedTest
  @ValueSource(strings = {"0912 345 678", "+84912345678", "+12025550123", "+442079460000"})
  void shouldAcceptValidPhoneAcrossAllAccountWorkflows(String phone) {
    for (Object request : requests(phone)) {
      assertThat(VALIDATOR.validate(request)).isEmpty();
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"   ", "+84", "123456789", "09abc12345678", "09123456789"})
  void shouldReturnPhoneFieldErrorsWhenInputIsInvalid(String phone) {
    for (Object request : requests(phone)) {
      assertThat(VALIDATOR.validate(request))
          .anyMatch(violation -> violation.getPropertyPath().toString().equals("phone"));
    }
  }

  @Test
  void shouldAllowGoogleLoginWithoutPhoneUntilEnrollmentIsNeeded() {
    assertThat(VALIDATOR.validate(new GoogleSignInRequest("credential", null))).isEmpty();
  }

  private static List<Object> requests(String phone) {
    return List.of(
        new RegisterRequest("user@example.com", "abcdefgh", "Test User", phone),
        new UpdateProfileRequest("Test User", phone, 1L),
        new CreateAdminUserRequest("Test User", "user@example.com", phone, List.of("CUSTOMER")),
        new GoogleSignInRequest("credential", phone));
  }
}
