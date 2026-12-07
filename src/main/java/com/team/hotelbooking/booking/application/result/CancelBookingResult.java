package com.team.hotelbooking.booking.application.result;

public record CancelBookingResult(
    String status,
    String currency,
    long cancellationFeeAmount,
    long refundAmount,
    String refundStatus) {
  public CancelBookingResult(
      String status, String currency, long refundAmount, String refundStatus) {
    this(status, currency, 0L, refundAmount, refundStatus);
  }

  public CancelBookingResult(String status, String currency) {
    this(status, currency, 0L, 0L, "NOT_REQUIRED");
  }
}
