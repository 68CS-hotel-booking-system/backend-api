package com.team.hotelbooking.pricing.application.result;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.team.hotelbooking.pricing.application.result.StayQuoteResult.ItemQuoteResult;
import com.team.hotelbooking.pricing.application.result.StayQuoteResult.NightlyPriceResult;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Tính bất biến danh sách trong StayQuoteResult")
class StayQuoteResultImmutabilityTests {

  @Test
  @DisplayName("ItemQuoteResult sao chép phòng thủ danh sách nightlyPrices và xử lý null")
  void shouldDefensivelyCopyNightlyPrices() {
    // Given
    List<NightlyPriceResult> mutable = new ArrayList<>();
    mutable.add(new NightlyPriceResult(LocalDate.of(2026, 12, 15), 800_000L));

    // When
    ItemQuoteResult item =
        new ItemQuoteResult(
            UUID.randomUUID(), "Deluxe", 1, 2, 0, 0, 800_000L, 0L, 0L, 0L, 0L, 800_000L, mutable);
    mutable.clear();
    ItemQuoteResult emptyItem =
        new ItemQuoteResult(
            UUID.randomUUID(), "Deluxe", 1, 2, 0, 0, 800_000L, 0L, 0L, 0L, 0L, 800_000L, null);

    // Then
    assertThat(item.nightlyPrices()).hasSize(1);
    assertThatThrownBy(
            () ->
                item.nightlyPrices()
                    .add(new NightlyPriceResult(LocalDate.of(2026, 12, 16), 800_000L)))
        .isInstanceOf(UnsupportedOperationException.class);
    assertThat(emptyItem.nightlyPrices()).isEmpty();
  }
}
