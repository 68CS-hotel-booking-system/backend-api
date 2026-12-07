package com.team.hotelbooking.pricing.domain.model;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public record StayQuote(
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
    List<ItemQuote> items,
    String cancellationPolicy,
    int freeCancellationHours,
    int partialRefundHours,
    int partialRefundPercent) {

  public StayQuote(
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
      List<ItemQuote> items) {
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

  public record ItemQuote(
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
      List<NightlyPrice> nightlyPrices) {}

  public record NightlyPrice(LocalDate stayDate, long unitPrice) {}
}
