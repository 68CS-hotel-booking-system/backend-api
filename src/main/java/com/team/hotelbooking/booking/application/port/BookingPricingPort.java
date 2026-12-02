package com.team.hotelbooking.booking.application.port;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public interface BookingPricingPort {

  CalculatedStayQuote calculateQuote(StayQuoteCriteria criteria);

  record StayQuoteCriteria(
      UUID hotelId,
      LocalDate checkIn,
      LocalDate checkOut,
      LocalTime expectedCheckInTime,
      LocalTime expectedCheckOutTime,
      List<StayQuoteItemCriteria> items,
      String voucherCode) {
    public StayQuoteCriteria(
        UUID hotelId,
        LocalDate checkIn,
        LocalDate checkOut,
        LocalTime expectedCheckInTime,
        LocalTime expectedCheckOutTime,
        List<StayQuoteItemCriteria> items) {
      this(hotelId, checkIn, checkOut, expectedCheckInTime, expectedCheckOutTime, items, null);
    }
  }

  record StayQuoteItemCriteria(UUID roomTypeId, int quantity, int adults, int children) {}

  record CalculatedStayQuote(
      UUID hotelId,
      LocalDate checkIn,
      LocalDate checkOut,
      int days,
      int nights,
      LocalTime standardCheckInTime,
      LocalTime standardCheckOutTime,
      LocalTime expectedCheckInTime,
      LocalTime expectedCheckOutTime,
      String currency,
      long roomSubtotalAmount,
      long earlyCheckInSurchargeAmount,
      long lateCheckOutSurchargeAmount,
      long extraGuestSurchargeAmount,
      long surchargeAmount,
      long subtotalAmount,
      long discountAmount,
      long totalAmount,
      List<CalculatedItemQuote> items,
      String cancellationPolicy,
      int freeCancellationHours,
      int partialRefundHours,
      int partialRefundPercent) {
    public CalculatedStayQuote(
        UUID hotelId,
        LocalDate checkIn,
        LocalDate checkOut,
        int days,
        int nights,
        LocalTime standardCheckInTime,
        LocalTime standardCheckOutTime,
        LocalTime expectedCheckInTime,
        LocalTime expectedCheckOutTime,
        String currency,
        long roomSubtotalAmount,
        long earlyCheckInSurchargeAmount,
        long lateCheckOutSurchargeAmount,
        long extraGuestSurchargeAmount,
        long surchargeAmount,
        long subtotalAmount,
        long discountAmount,
        long totalAmount,
        List<CalculatedItemQuote> items) {
      this(
          hotelId,
          checkIn,
          checkOut,
          days,
          nights,
          standardCheckInTime,
          standardCheckOutTime,
          expectedCheckInTime,
          expectedCheckOutTime,
          currency,
          roomSubtotalAmount,
          earlyCheckInSurchargeAmount,
          lateCheckOutSurchargeAmount,
          extraGuestSurchargeAmount,
          surchargeAmount,
          subtotalAmount,
          discountAmount,
          totalAmount,
          items,
          "FLEXIBLE",
          24,
          0,
          0);
    }
  }

  record CalculatedItemQuote(
      UUID roomTypeId,
      String roomTypeName,
      int quantity,
      int adults,
      int children,
      int extraGuests,
      long roomSubtotalAmount,
      long earlyCheckInSurchargeAmount,
      long lateCheckOutSurchargeAmount,
      long extraGuestSurchargeAmount,
      long surchargeAmount,
      long subtotalAmount,
      List<CalculatedNightlyPrice> nightlyPrices) {}

  record CalculatedNightlyPrice(LocalDate stayDate, long unitPrice) {}
}
