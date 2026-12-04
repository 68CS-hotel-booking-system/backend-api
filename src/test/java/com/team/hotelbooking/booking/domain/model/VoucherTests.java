package com.team.hotelbooking.booking.domain.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.team.hotelbooking.booking.domain.exception.BookingErrorCode;
import com.team.hotelbooking.booking.domain.exception.BookingException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("Điều kiện và số tiền giảm voucher")
class VoucherTests {
  private static final UUID HOTEL = UUID.fromString("30000000-0000-0000-0000-000000000003");
  private static final Instant START = Instant.parse("2026-11-23T00:00:00Z");

  private Voucher voucher(Voucher.DiscountType type, Long cap) {
    return new Voucher(
        UUID.randomUUID(),
        HOTEL,
        "STAY",
        "Ưu đãi lưu trú",
        type,
        type == Voucher.DiscountType.PERCENTAGE ? new BigDecimal("12.50") : null,
        type == Voucher.DiscountType.FIXED_AMOUNT ? 200L : null,
        cap,
        100,
        10,
        1,
        START,
        START.plusSeconds(60),
        Voucher.Status.ACTIVE,
        Voucher.FundingSource.HOTEL);
  }

  @ParameterizedTest
  @CsvSource({
    "PERCENTAGE, 101, , 12",
    "PERCENTAGE, 1000, 100, 100",
    "FIXED_AMOUNT, 1000, , 200",
    "FIXED_AMOUNT, 1000, 100, 100"
  })
  @DisplayName("Làm tròn xuống đến đồng và áp trần cho cả hai cách giảm")
  void shouldCalculateDiscountWithRoundingAndCap(
      Voucher.DiscountType type, long subtotal, Long cap, long expected) {
    // Given
    Voucher voucher = voucher(type, cap);
    voucher.validateConfiguration();

    // When / Then
    assertEquals(expected, voucher.discountFor(HOTEL, subtotal, START));
  }

  @ParameterizedTest
  @CsvSource({"-1, 1000", "60, 1000", "0, 99"})
  @DisplayName("Từ chối trước hiệu lực, tại hạn kết thúc và dưới đơn tối thiểu")
  void shouldRejectOutsideValidityOrMinimum(long seconds, long subtotal) {
    // Given
    Voucher voucher = voucher(Voucher.DiscountType.PERCENTAGE, null);

    // When
    BookingException error =
        assertThrows(
            BookingException.class,
            () -> voucher.discountFor(HOTEL, subtotal, START.plusSeconds(seconds)));

    // Then
    assertEquals(BookingErrorCode.VOUCHER_INVALID, error.code());
  }

  @ParameterizedTest
  @CsvSource({"100", "200"})
  @DisplayName("Từ chối mã giảm hết tiền hoặc vượt giá trị đơn")
  void shouldRejectDiscountCoveringEntireBooking(long subtotal) {
    // Given
    Voucher voucher = voucher(Voucher.DiscountType.FIXED_AMOUNT, null);

    // When / Then
    assertThrows(BookingException.class, () -> voucher.discountFor(HOTEL, subtotal, START));
  }

  @Test
  @DisplayName("Từ chối voucher của khách sạn khác")
  void shouldRejectAnotherHotel() {
    // Given
    Voucher voucher = voucher(Voucher.DiscountType.PERCENTAGE, null);

    // When / Then
    assertThrows(BookingException.class, () -> voucher.discountFor(UUID.randomUUID(), 1000, START));
  }
}
