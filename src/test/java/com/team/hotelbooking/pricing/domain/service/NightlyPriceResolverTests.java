package com.team.hotelbooking.pricing.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.team.hotelbooking.pricing.domain.exception.PricingErrorCode;
import com.team.hotelbooking.pricing.domain.exception.PricingException;
import com.team.hotelbooking.pricing.domain.model.StayQuote.NightlyPrice;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("Quy tắc giá từng đêm dùng chung cho báo giá và tìm kiếm (PR-02)")
class NightlyPriceResolverTests {
  private static final LocalDate CHECK_IN = LocalDate.of(2026, 12, 1);
  private static final LocalDate CHECK_OUT = LocalDate.of(2026, 12, 4);

  @ParameterizedTest(name = "Base={0}, rate={1} → giá={2}, nguồn={3}")
  @CsvSource(
      value = {
        "0,NULL,NULL,NONE", "500000,NULL,500000,BASE",
        "0,700000,700000,RATE", "500000,700000,700000,RATE",
        "0,0,NULL,NONE", "500000,0,NULL,NONE",
        "0,-1,NULL,NONE", "500000,-1,NULL,NONE"
      },
      nullValues = "NULL")
  @DisplayName(
      "Giá một ngày và kỳ lưu trú đều khớp bảng giá kỳ vọng, không tự suy expected từ resolver")
  void shouldResolveKnownPriceWhenBaseOrCustomRateIsProvided(
      long basePrice, Long customRate, Long expectedAmount, String expectedSource) {
    // Given
    Map<LocalDate, Long> rates = customRate == null ? Map.of() : Map.of(CHECK_IN, customRate);

    // When
    var effective = NightlyPriceResolver.resolveNight(basePrice, customRate);
    var stay = NightlyPriceResolver.resolve(basePrice, rates, CHECK_IN, CHECK_IN.plusDays(1));

    // Then
    assertThat(effective.amount()).isEqualTo(expectedAmount);
    assertThat(effective.source().name()).isEqualTo(expectedSource);
    assertThat(stay.sellable()).isEqualTo(expectedAmount != null);
    if (expectedAmount != null) {
      assertThat(stay.totalAmount()).isEqualTo(expectedAmount);
      assertThat(stay.nightlyPrices()).containsExactly(new NightlyPrice(CHECK_IN, expectedAmount));
    } else {
      assertThat(stay.firstUnpricedNight()).isEqualTo(CHECK_IN);
      assertThat(stay.nightlyPrices()).isEmpty();
    }
  }

  @Nested
  @DisplayName("NightlyPriceResolver.resolve")
  class ResolveTests {
    @Test
    @DisplayName("Ưu tiên room_rates, đêm không có giá riêng dùng base_price")
    void shouldPreferDailyRateWhenPresentAndUseBasePriceForOtherNights() {
      // Given
      Map<LocalDate, Long> rates = Map.of(CHECK_IN.plusDays(1), 1_500_000L);

      // When
      var result = NightlyPriceResolver.resolve(1_000_000L, rates, CHECK_IN, CHECK_OUT);

      // Then
      assertThat(result.sellable()).isTrue();
      assertThat(result.nightlyPrices())
          .containsExactly(
              new NightlyPrice(CHECK_IN, 1_000_000L),
              new NightlyPrice(CHECK_IN.plusDays(1), 1_500_000L),
              new NightlyPrice(CHECK_IN.plusDays(2), 1_000_000L));
      assertThat(result.totalAmount()).isEqualTo(3_500_000L);
    }

    @Test
    @DisplayName("Dừng tại đêm thiếu giá khi base_price bằng 0")
    void shouldBeUnsellableWhenOneNightHasNoValidPrice() {
      // Given
      Map<LocalDate, Long> rates = Map.of(CHECK_IN, 900_000L, CHECK_IN.plusDays(2), 900_000L);

      // When
      var result = NightlyPriceResolver.resolve(0L, rates, CHECK_IN, CHECK_OUT);

      // Then
      assertThat(result.sellable()).isFalse();
      assertThat(result.firstUnpricedNight()).isEqualTo(CHECK_IN.plusDays(1));
    }

    @Test
    @DisplayName("Giá riêng bằng 0 không được thay bằng base_price dương")
    void shouldBeUnsellableWhenCustomRateIsZero() {
      // When
      var result =
          NightlyPriceResolver.resolve(1_000_000L, Map.of(CHECK_IN, 0L), CHECK_IN, CHECK_OUT);

      // Then
      assertThat(result.sellable()).isFalse();
    }
  }

  @Nested
  @DisplayName("NightlyPriceResolver.validateStay")
  class ValidateStayTests {
    @Test
    @DisplayName("Từ chối quá 30 đêm")
    void shouldRejectStayWhenItExceedsThirtyNights() {
      // When / Then
      assertThatThrownBy(
              () -> NightlyPriceResolver.validateStay(CHECK_IN, CHECK_IN.plusDays(31), CHECK_IN))
          .isInstanceOfSatisfying(
              PricingException.class,
              error -> assertThat(error.code()).isEqualTo(PricingErrorCode.MAX_STAY_EXCEEDED));
    }

    @Test
    @DisplayName("Từ chối ngày nhận phòng trong quá khứ")
    void shouldRejectStayWhenCheckInIsInPast() {
      // When / Then
      assertThatThrownBy(
              () -> NightlyPriceResolver.validateStay(CHECK_IN, CHECK_OUT, CHECK_IN.plusDays(1)))
          .isInstanceOfSatisfying(
              PricingException.class,
              error -> assertThat(error.code()).isEqualTo(PricingErrorCode.INVALID_DATE_RANGE));
    }

    @Test
    @DisplayName("Từ chối đặt nhận phòng hôm nay khi đã qua giờ chốt trong ngày (22:00)")
    void shouldRejectSameDayWhenPastCutoffAndAllowTomorrow() {
      LocalDate tomorrow = CHECK_IN.plusDays(1);
      assertThatThrownBy(
              () -> NightlyPriceResolver.validateStay(CHECK_IN, tomorrow, CHECK_IN, tomorrow))
          .isInstanceOfSatisfying(
              PricingException.class,
              error -> {
                assertThat(error.code()).isEqualTo(PricingErrorCode.INVALID_DATE_RANGE);
                assertThat(error.getMessage()).contains("22:00");
              });

      NightlyPriceResolver.validateStay(tomorrow, tomorrow.plusDays(1), CHECK_IN, tomorrow);
    }
  }
}
