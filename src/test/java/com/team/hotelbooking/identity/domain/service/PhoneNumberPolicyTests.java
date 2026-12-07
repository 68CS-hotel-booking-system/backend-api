package com.team.hotelbooking.identity.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Chuẩn hóa số điện thoại mặc định Việt Nam và hỗ trợ quốc tế")
class PhoneNumberPolicyTests {

  @ParameterizedTest
  @CsvSource({
    "0912 345 678,+84912345678",
    "912345678,+84912345678",
    "84912345678,+84912345678",
    "+84 0912-345-678,+84912345678",
    "0084 912345678,+84912345678",
    "024 3825 1234,+842438251234",
    "+1 (202) 555-0123,+12025550123",
    "+82 010-1234-5678,+821012345678",
    "+81 090-1234-5678,+819012345678",
    "+44 20 7946 0000,+442079460000"
  })
  @DisplayName("Nhận số Việt Nam và số quốc tế, lưu thống nhất mã quốc gia")
  void shouldNormalizePhoneWhenNumberIsValid(String input, String expected) {
    // When
    String normalized = PhoneNumberPolicy.normalize(input);

    // Then
    assertThat(normalized).isEqualTo(expected);
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(
      strings = {
        "   ",
        "+84",
        "123456789",
        "+84123456789",
        "0123456789",
        "091234567",
        "09123456789",
        "09abc12345678",
        "0912_345678",
        "0912\t345678",
        "+84+84912345678",
        "+11234567890",
        "+1202555",
        "+820101234",
        "+819012",
        "+1234567890123456"
      })
  @DisplayName("Chặn số rỗng, ký tự lạ, đầu số và độ dài sai")
  void shouldRejectPhoneWhenNumberIsInvalid(String input) {
    // When / Then
    assertThatThrownBy(() -> PhoneNumberPolicy.normalize(input))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.VALIDATION_FAILED));
  }
}
