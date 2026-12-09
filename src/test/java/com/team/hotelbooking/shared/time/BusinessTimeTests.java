package com.team.hotelbooking.shared.time;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("BusinessTime")
class BusinessTimeTests {

  @Test
  @DisplayName("Cho phép đặt trong ngày lúc 17:00 và 21:59:59 giờ Việt Nam")
  void shouldAllowSameDayBookingBefore2200Vn() {
    Clock at1700 = Clock.fixed(Instant.parse("2026-12-09T10:00:00Z"), ZoneOffset.UTC);
    Clock at2159 = Clock.fixed(Instant.parse("2026-12-09T14:59:59Z"), ZoneOffset.UTC);

    assertThat(BusinessTime.isPastSameDayBookingCutoff(at1700)).isFalse();
    assertThat(BusinessTime.earliestBookableCheckInDate(at1700))
        .isEqualTo(LocalDate.of(2026, 12, 9));

    assertThat(BusinessTime.isPastSameDayBookingCutoff(at2159)).isFalse();
    assertThat(BusinessTime.earliestBookableCheckInDate(at2159))
        .isEqualTo(LocalDate.of(2026, 12, 9));
  }

  @Test
  @DisplayName("Từ đúng 22:00 trở đi phải đẩy ngày nhận phòng sớm nhất sang ngày hôm sau")
  void shouldAdvanceEarliestCheckInToTomorrowFrom2200Vn() {
    Clock at2200 = Clock.fixed(Instant.parse("2026-12-09T15:00:00Z"), ZoneOffset.UTC);
    Clock at2330 = Clock.fixed(Instant.parse("2026-12-09T16:30:00Z"), ZoneOffset.UTC);

    assertThat(BusinessTime.isPastSameDayBookingCutoff(at2200)).isTrue();
    assertThat(BusinessTime.earliestBookableCheckInDate(at2200))
        .isEqualTo(LocalDate.of(2026, 12, 10));

    assertThat(BusinessTime.isPastSameDayBookingCutoff(at2330)).isTrue();
    assertThat(BusinessTime.earliestBookableCheckInDate(at2330))
        .isEqualTo(LocalDate.of(2026, 12, 10));
  }
}
