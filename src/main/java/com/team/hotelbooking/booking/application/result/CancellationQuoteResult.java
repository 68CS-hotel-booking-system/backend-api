package com.team.hotelbooking.booking.application.result;

import java.time.Instant;

public record CancellationQuoteResult(
    boolean canCancel,
    String message,
    long expectedVersion,
    long refundAmount,
    String currency,
    Instant cutoff,
    String cancellationPolicy,
    int refundPercent,
    long cancellationFeeAmount,
    Instant freeCancellationUntil,
    Instant partialRefundUntil,
    String refundChannel) {

  public CancellationQuoteResult(
      boolean canCancel,
      String message,
      long expectedVersion,
      long refundAmount,
      String currency,
      Instant cutoff) {
    this(
        canCancel,
        message,
        expectedVersion,
        refundAmount,
        currency,
        cutoff,
        "FLEXIBLE",
        refundAmount > 0 ? 100 : 0,
        0L,
        cutoff,
        null,
        refundAmount > 0 ? "VNPAY_ORIGINAL" : null);
  }
}
