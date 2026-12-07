package com.team.hotelbooking.payment.application.port;

import com.team.hotelbooking.payment.domain.model.Refund;
import java.time.Instant;
import java.util.UUID;

public interface RefundRegistrationPort {
  default Refund register(
      UUID paymentId,
      PaymentBookingPort.BookingPaymentSnapshot booking,
      long amount,
      String currency,
      String reason,
      String customerNote,
      Instant now) {
    return register(
        paymentId,
        booking,
        amount,
        currency,
        reason,
        customerNote,
        "VNPAY_ORIGINAL",
        null,
        null,
        now);
  }

  Refund register(
      UUID paymentId,
      PaymentBookingPort.BookingPaymentSnapshot booking,
      long amount,
      String currency,
      String reason,
      String customerNote,
      String refundChannel,
      String originalTransactionNo,
      Instant originalPaidAt,
      Instant now);
}
