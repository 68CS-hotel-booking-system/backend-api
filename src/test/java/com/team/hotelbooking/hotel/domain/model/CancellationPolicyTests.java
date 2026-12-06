package com.team.hotelbooking.hotel.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.team.hotelbooking.hotel.domain.exception.HotelException;
import org.junit.jupiter.api.Test;

class CancellationPolicyTests {

  @Test
  void shouldBuildDefaultsForAllThreePolicyTypes() {
    CancellationPolicy flexible =
        CancellationPolicy.of(CancellationPolicy.Type.FLEXIBLE, null, null, null);
    assertThat(flexible.type()).isEqualTo(CancellationPolicy.Type.FLEXIBLE);
    assertThat(flexible.freeCancellationHours()).isEqualTo(24);
    assertThat(flexible.partialRefundHours()).isZero();
    assertThat(flexible.partialRefundPercent()).isZero();

    CancellationPolicy moderate =
        CancellationPolicy.of(CancellationPolicy.Type.MODERATE, null, null, null);
    assertThat(moderate.type()).isEqualTo(CancellationPolicy.Type.MODERATE);
    assertThat(moderate.freeCancellationHours()).isEqualTo(168);
    assertThat(moderate.partialRefundHours()).isEqualTo(48);
    assertThat(moderate.partialRefundPercent()).isEqualTo(50);

    CancellationPolicy nonRefundable =
        CancellationPolicy.of(CancellationPolicy.Type.NON_REFUNDABLE, null, null, null);
    assertThat(nonRefundable.type()).isEqualTo(CancellationPolicy.Type.NON_REFUNDABLE);
    assertThat(nonRefundable.freeCancellationHours()).isZero();
    assertThat(nonRefundable.partialRefundHours()).isZero();
    assertThat(nonRefundable.partialRefundPercent()).isZero();
  }

  @Test
  void shouldRejectInvalidPolicyParameters() {
    assertThatThrownBy(() -> CancellationPolicy.parse("UNKNOWN", 24, 0, 0))
        .isInstanceOf(HotelException.class);
    assertThatThrownBy(() -> CancellationPolicy.of(CancellationPolicy.Type.FLEXIBLE, 0, 0, 0))
        .isInstanceOf(HotelException.class);
    assertThatThrownBy(() -> CancellationPolicy.of(CancellationPolicy.Type.MODERATE, 48, 48, 50))
        .isInstanceOf(HotelException.class);
    assertThatThrownBy(() -> CancellationPolicy.of(CancellationPolicy.Type.MODERATE, 168, 48, 100))
        .isInstanceOf(HotelException.class);
    assertThatThrownBy(
            () -> CancellationPolicy.of(CancellationPolicy.Type.NON_REFUNDABLE, 24, 0, 0))
        .isInstanceOf(HotelException.class);
  }
}
