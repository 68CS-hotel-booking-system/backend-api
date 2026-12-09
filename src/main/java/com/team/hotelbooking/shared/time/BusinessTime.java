package com.team.hotelbooking.shared.time;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/** Ngày nghiệp vụ cho các khách sạn tại Việt Nam; thời điểm lưu trữ vẫn dùng Instant/UTC. */
public final class BusinessTime {

  public static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  public static final LocalTime SAME_DAY_BOOKING_CUTOFF = LocalTime.of(22, 0);
  public static final String SAME_DAY_CUTOFF_MESSAGE =
      "Đã quá 22:00 — không thể đặt phòng nhận ngay trong hôm nay. Vui lòng chọn ngày nhận phòng từ ngày mai.";

  private BusinessTime() {}

  public static LocalDate today(Clock clock) {
    return LocalDate.now(clock.withZone(ZONE));
  }

  public static boolean isPastSameDayBookingCutoff(Clock clock) {
    return !ZonedDateTime.now(clock.withZone(ZONE)).toLocalTime().isBefore(SAME_DAY_BOOKING_CUTOFF);
  }

  public static LocalDate earliestBookableCheckInDate(Clock clock) {
    ZonedDateTime now = ZonedDateTime.now(clock.withZone(ZONE));
    return now.toLocalTime().isBefore(SAME_DAY_BOOKING_CUTOFF)
        ? now.toLocalDate()
        : now.toLocalDate().plusDays(1);
  }
}
