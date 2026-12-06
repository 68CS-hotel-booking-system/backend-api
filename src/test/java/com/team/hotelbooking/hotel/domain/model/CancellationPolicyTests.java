package com.team.hotelbooking.hotel.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.team.hotelbooking.hotel.domain.exception.HotelErrorCode;
import com.team.hotelbooking.hotel.domain.exception.HotelException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("Chính sách hủy và các bậc hoàn tiền mặc định")
class CancellationPolicyTests {
  @ParameterizedTest(name = "{0}: miễn phí={1}h, một phần={2}h/{3}%")
  @CsvSource({"FLEXIBLE,24,0,0", "MODERATE,168,48,50", "NON_REFUNDABLE,0,0,0"})
  @DisplayName("Mỗi loại chính sách có cấu hình mặc định xác định")
  void shouldApplyKnownDefaultsWhenPolicyParametersAreOmitted(
      CancellationPolicy.Type type, int freeHours, int partialHours, int percent) {
    // When
    var policy = CancellationPolicy.of(type, null, null, null);

    // Then
    assertThat(policy.type()).isEqualTo(type);
    assertThat(policy.freeCancellationHours()).isEqualTo(freeHours);
    assertThat(policy.partialRefundHours()).isEqualTo(partialHours);
    assertThat(policy.partialRefundPercent()).isEqualTo(percent);
  }

  @ParameterizedTest(name = "{0}: miễn phí={1}h, một phần={2}h/{3}%")
  @CsvSource({
    "UNKNOWN,24,0,0",
    "FLEXIBLE,0,0,0",
    "MODERATE,48,48,50",
    "MODERATE,168,48,100",
    "NON_REFUNDABLE,24,0,0"
  })
  @DisplayName("Từng cấu hình sai bị từ chối bằng mã lỗi nghiệp vụ")
  void shouldRejectPolicyWhenTypeOrTierParametersAreInvalid(
      String type, int freeHours, int partialHours, int percent) {
    // When / Then
    assertThatThrownBy(() -> CancellationPolicy.parse(type, freeHours, partialHours, percent))
        .isInstanceOfSatisfying(
            HotelException.class,
            error -> assertThat(error.getErrorCode()).isEqualTo(HotelErrorCode.VALIDATION_FAILED));
  }
}
