package com.team.hotelbooking.booking;

import java.time.Instant;
import java.util.UUID;

public interface BookingCancellationPaymentPolicy {
  boolean hasPaymentRisk(UUID bookingId, Instant now);

  long paidAmount(UUID bookingId);

  RefundSummary refundSummary(UUID bookingId);

  RefundSummary registerPaidCancellation(UUID bookingId, String reason, Instant now);

  default RefundSummary registerPaidCancellation(
      UUID bookingId, long refundAmount, String reason, Instant now) {
    return registerPaidCancellation(bookingId, reason, now);
  }

  record RefundSummary(long amount, String status) {}
}
