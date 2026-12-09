package com.team.hotelbooking.booking.application.result;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.team.hotelbooking.booking.application.result.BookingDetailResult.BookingItemResult;
import com.team.hotelbooking.booking.application.result.BookingDetailResult.NightlyPriceResult;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Tính bất biến danh sách trong BookingDetailResult")
class BookingDetailResultImmutabilityTests {

  @Test
  @DisplayName("BookingItemResult sao chép phòng thủ danh sách nightlyPrices")
  void shouldDefensivelyCopyNightlyPricesInBookingItemResult() {
    // Given
    List<NightlyPriceResult> mutablePrices = new ArrayList<>();
    mutablePrices.add(new NightlyPriceResult(LocalDate.of(2026, 12, 15), 900_000L));

    // When
    BookingItemResult item =
        new BookingItemResult(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "Standard",
            1,
            2,
            0,
            0,
            900_000L,
            0L,
            0L,
            0L,
            0L,
            900_000L,
            mutablePrices);
    mutablePrices.clear();

    // Then
    assertThat(item.nightlyPrices()).hasSize(1);
    assertThatThrownBy(
            () ->
                item.nightlyPrices()
                    .add(new NightlyPriceResult(LocalDate.of(2026, 12, 16), 900_000L)))
        .isInstanceOf(UnsupportedOperationException.class);
  }

  @Test
  @DisplayName("BookingItemResult chuyển danh sách nightlyPrices null thành danh sách rỗng")
  void shouldConvertNullNightlyPricesToEmptyList() {
    // Given / When
    BookingItemResult item =
        new BookingItemResult(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "Standard",
            1,
            2,
            0,
            0,
            900_000L,
            0L,
            0L,
            0L,
            0L,
            900_000L,
            null);

    // Then
    assertThat(item.nightlyPrices()).isEmpty();
  }
}
