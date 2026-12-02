package com.team.hotelbooking.payment.application.port;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public interface VnpayGateway {
  boolean enabled();

  boolean matchesMerchant(String tmnCode);

  boolean verify(Map<String, String> parameters);

  String createQr(
      UUID paymentId,
      long amountVnd,
      String bookingCode,
      Instant createdAt,
      Instant expiresAt,
      String ipAddress);

  String createUrl(
      UUID paymentId,
      long amountVnd,
      String bookingCode,
      Instant createdAt,
      Instant expiresAt,
      String ipAddress);

  default VnpayRefundResponse refund(VnpayRefundRequest request) {
    throw new com.team.hotelbooking.payment.domain.exception.FinanceException(
        com.team.hotelbooking.payment.domain.exception.FinanceErrorCode.PAYMENT_UNAVAILABLE);
  }

  record VnpayRefundRequest(
      UUID paymentId,
      long refundAmountVnd,
      boolean partial,
      String originalTransactionNo,
      Instant originalPaidAt,
      String createdBy,
      Instant requestedAt,
      String ipAddress,
      String orderInfo) {}

  record VnpayRefundResponse(
      boolean success, String responseCode, String message, String transactionNo) {}
}
