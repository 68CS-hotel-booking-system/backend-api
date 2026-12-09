package com.team.hotelbooking.payment.domain.model;

import com.team.hotelbooking.payment.domain.exception.*;
import java.time.Instant;
import java.util.UUID;

public record Refund(
    UUID id,
    UUID paymentId,
    UUID bookingId,
    UUID customerId,
    UUID hotelId,
    String bookingCode,
    String bookerName,
    String bookerEmail,
    String bookerPhone,
    long amount,
    String currency,
    String reason,
    String customerNote,
    Status status,
    String settlementReference,
    String note,
    String refundChannel,
    String originalTransactionNo,
    Instant originalPaidAt,
    Instant createdAt,
    Instant updatedAt,
    Instant completedAt,
    long version) {
  public Refund(
      UUID id,
      UUID paymentId,
      UUID bookingId,
      UUID customerId,
      UUID hotelId,
      String bookingCode,
      String bookerName,
      String bookerEmail,
      String bookerPhone,
      long amount,
      String currency,
      String reason,
      String customerNote,
      Status status,
      String settlementReference,
      String note,
      Instant createdAt,
      Instant updatedAt,
      Instant completedAt,
      long version) {
    this(
        id,
        paymentId,
        bookingId,
        customerId,
        hotelId,
        bookingCode,
        bookerName,
        bookerEmail,
        bookerPhone,
        amount,
        currency,
        reason,
        customerNote,
        status,
        settlementReference,
        note,
        "VNPAY_ORIGINAL",
        null,
        null,
        createdAt,
        updatedAt,
        completedAt,
        version);
  }

  public enum Status {
    PENDING,
    PROCESSING,
    COMPLETED
  }

  public static Refund pending(
      UUID paymentId,
      UUID bookingId,
      UUID customerId,
      UUID hotelId,
      String bookingCode,
      String name,
      String email,
      String phone,
      long amount,
      String currency,
      String reason,
      String customerNote,
      Instant now) {
    return pending(
        paymentId,
        bookingId,
        customerId,
        hotelId,
        bookingCode,
        name,
        email,
        phone,
        amount,
        currency,
        reason,
        customerNote,
        "VNPAY_ORIGINAL",
        null,
        null,
        now);
  }

  public static Refund pending(
      UUID paymentId,
      UUID bookingId,
      UUID customerId,
      UUID hotelId,
      String bookingCode,
      String name,
      String email,
      String phone,
      long amount,
      String currency,
      String reason,
      String customerNote,
      String refundChannel,
      String originalTransactionNo,
      Instant originalPaidAt,
      Instant now) {
    if (amount <= 0 || !"VND".equals(currency))
      throw new FinanceException(FinanceErrorCode.INVALID_REFUND);
    return new Refund(
        UUID.randomUUID(),
        paymentId,
        bookingId,
        customerId,
        hotelId,
        bookingCode,
        name,
        email,
        phone,
        amount,
        currency,
        reason,
        customerNote,
        Status.PENDING,
        null,
        null,
        refundChannel == null ? "VNPAY_ORIGINAL" : refundChannel,
        originalTransactionNo,
        originalPaidAt,
        now,
        now,
        null,
        0);
  }

  public Refund process(Status next, String reference, String response, Instant now) {
    String rawText = response == null ? "" : response.trim();
    String ref = reference == null ? "" : reference.trim();
    if (rawText.length() > 1000 || ref.length() > 100)
      throw new FinanceException(FinanceErrorCode.INVALID_REFUND);
    if (!(status == Status.PENDING && (next == Status.PROCESSING || next == Status.COMPLETED)
        || status == Status.PROCESSING && next == Status.COMPLETED))
      throw new FinanceException(FinanceErrorCode.INVALID_REFUND_TRANSITION);
    String text =
        !rawText.isEmpty()
            ? rawText
            : next == Status.COMPLETED
                ? "Admin đã xác nhận hoàn tiền."
                : "Admin đã tiếp nhận xử lý hoàn tiền.";
    String resolvedRef =
        next == Status.COMPLETED
            ? (ref.isEmpty()
                ? "MANUAL-"
                    + bookingCode
                    + "-"
                    + id.toString().substring(0, 8).toUpperCase(java.util.Locale.ROOT)
                : ref)
            : null;
    return new Refund(
        id,
        paymentId,
        bookingId,
        customerId,
        hotelId,
        bookingCode,
        bookerName,
        bookerEmail,
        bookerPhone,
        amount,
        currency,
        reason,
        customerNote,
        next,
        resolvedRef,
        text,
        refundChannel,
        originalTransactionNo,
        originalPaidAt,
        createdAt,
        now,
        next == Status.COMPLETED ? now : null,
        version + 1);
  }

  public Refund completeViaVnpay(String reference, String response, Instant now) {
    String text = response == null ? "" : response.trim();
    String ref = reference == null ? "" : reference.trim();
    if (text.isEmpty() || text.length() > 1000 || ref.isEmpty() || ref.length() > 100)
      throw new FinanceException(FinanceErrorCode.INVALID_REFUND);
    if (status == Status.COMPLETED)
      throw new FinanceException(FinanceErrorCode.INVALID_REFUND_TRANSITION);
    return new Refund(
        id,
        paymentId,
        bookingId,
        customerId,
        hotelId,
        bookingCode,
        bookerName,
        bookerEmail,
        bookerPhone,
        amount,
        currency,
        reason,
        customerNote,
        Status.COMPLETED,
        ref,
        text,
        refundChannel,
        originalTransactionNo,
        originalPaidAt,
        createdAt,
        now,
        now,
        version + 1);
  }
}
