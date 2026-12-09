package com.team.hotelbooking.booking.application.usecase.impl;

import com.team.hotelbooking.booking.BookingCancellationPaymentPolicy;
import com.team.hotelbooking.booking.application.command.CancelBookingCommand;
import com.team.hotelbooking.booking.application.port.BookingIdentityPort;
import com.team.hotelbooking.booking.application.port.BookingInventoryPort;
import com.team.hotelbooking.booking.application.result.CancelBookingResult;
import com.team.hotelbooking.booking.application.usecase.CancelBookingUseCase;
import com.team.hotelbooking.booking.domain.exception.BookingErrorCode;
import com.team.hotelbooking.booking.domain.exception.BookingException;
import com.team.hotelbooking.booking.domain.model.Booking;
import com.team.hotelbooking.booking.domain.repository.BookingRepository;
import java.time.Clock;

public class CancelBookingService
    implements CancelBookingUseCase,
        com.team.hotelbooking.booking.application.usecase.GetCancellationQuoteUseCase {
  private final BookingRepository bookings;
  private final BookingIdentityPort accounts;
  private final BookingInventoryPort inventory;
  private final BookingCancellationPaymentPolicy payments;
  private final Clock clock;

  public CancelBookingService(
      BookingRepository bookings,
      BookingIdentityPort accounts,
      BookingInventoryPort inventory,
      BookingCancellationPaymentPolicy payments,
      Clock clock) {
    this.bookings = bookings;
    this.accounts = accounts;
    this.inventory = inventory;
    this.payments = payments;
    this.clock = clock;
  }

  private Booking owned(CancelBookingCommand command, boolean lock) {
    if (command == null || command.customerId() == null || command.bookingId() == null)
      throw new BookingException(BookingErrorCode.VALIDATION_FAILED);
    if (!accounts
        .findById(command.customerId())
        .map(BookingIdentityPort.AccountSnapshot::active)
        .orElse(false)) throw new BookingException(BookingErrorCode.ACCESS_DENIED);
    return (lock ? bookings.lockById(command.bookingId()) : bookings.findById(command.bookingId()))
        .filter(value -> value.customerId().equals(command.customerId()))
        .orElseThrow(() -> new BookingException(BookingErrorCode.BOOKING_NOT_FOUND));
  }

  private java.time.Instant cutoff(Booking booking) {
    java.time.LocalTime checkInTime =
        booking.standardCheckInTime() != null
            ? booking.standardCheckInTime()
            : booking.expectedCheckInTime();
    return booking
        .checkIn()
        .atTime(checkInTime)
        .atZone(com.team.hotelbooking.shared.time.BusinessTime.ZONE)
        .toInstant();
  }

  private static int resolveRefundPercent(Booking booking, java.time.Instant now) {
    if (booking.freeCancellationUntil() != null && now.isBefore(booking.freeCancellationUntil())) {
      return 100;
    }
    if (booking.partialRefundUntil() != null && now.isBefore(booking.partialRefundUntil())) {
      return booking.partialRefundPercent();
    }
    return 0;
  }

  public com.team.hotelbooking.booking.application.result.CancellationQuoteResult quote(
      CancelBookingCommand command) {
    var booking = owned(command, false);
    var now = clock.instant();
    var checkInCutoff = cutoff(booking);
    long paidAmount =
        booking.status() == Booking.Status.CONFIRMED ? payments.paidAmount(booking.id()) : 0;
    boolean pendingPaymentBlocked =
        booking.status() == Booking.Status.PENDING_PAYMENT
            && payments.hasPaymentRisk(booking.id(), now);
    boolean allowed =
        booking.status() == Booking.Status.CONFIRMED
            ? now.isBefore(checkInCutoff) && paidAmount > 0
            : booking.status() == Booking.Status.PENDING_PAYMENT && !pendingPaymentBlocked;
    int refundPercent = 0;
    long refundAmount = 0L;
    long cancellationFeeAmount = 0L;
    if (booking.status() == Booking.Status.CONFIRMED && allowed) {
      refundPercent = resolveRefundPercent(booking, now);
      refundAmount = Math.floorDiv(Math.multiplyExact(paidAmount, refundPercent), 100);
      cancellationFeeAmount = Math.subtractExact(paidAmount, refundAmount);
    }
    String message;
    if (!allowed) {
      message =
          booking.status() == Booking.Status.CONFIRMED
              ? "Chỉ được hủy đơn đã thanh toán trước giờ nhận phòng tiêu chuẩn và khi đã ghi nhận tiền thanh toán."
              : pendingPaymentBlocked
                  ? "Đơn đã ghi nhận thanh toán thành công, vui lòng tải lại trang để kiểm tra trạng thái mới nhất."
                  : "Trạng thái đơn hoặc giao dịch thanh toán không cho phép hủy.";
    } else if (booking.status() == Booking.Status.PENDING_PAYMENT) {
      message = "Hủy đơn chưa thanh toán, không mất phí.";
    } else if (refundPercent == 100) {
      message = "Hủy trong thời hạn miễn phí: hoàn 100% số tiền đã thu về VNPay ban đầu.";
    } else if (refundPercent > 0) {
      message =
          "Hủy trong thời hạn hoàn một phần: hoàn "
              + refundPercent
              + "% số tiền đã thu về VNPay ban đầu; giữ lại phí hủy "
              + (100 - refundPercent)
              + "%.";
    } else if ("NON_REFUNDABLE".equals(booking.cancellationPolicySnapshot())) {
      message =
          "Đơn thuộc gói Không hoàn tiền. Nếu hủy lúc này, phòng sẽ được giải phóng và không hoàn lại tiền (0 ₫).";
    } else {
      message =
          "Đơn đã qua mốc hoàn tiền của khách sạn. Nếu hủy lúc này, phòng sẽ được giải phóng và không hoàn lại tiền (0 ₫).";
    }
    return new com.team.hotelbooking.booking.application.result.CancellationQuoteResult(
        allowed,
        message,
        booking.version(),
        refundAmount,
        booking.currency(),
        checkInCutoff,
        booking.cancellationPolicySnapshot(),
        refundPercent,
        cancellationFeeAmount,
        booking.freeCancellationUntil(),
        booking.partialRefundUntil(),
        refundAmount > 0 ? "VNPAY_ORIGINAL" : null);
  }

  @Override
  public CancelBookingResult execute(CancelBookingCommand command) {
    var booking = owned(command, true);
    var now = clock.instant();
    if (command.reason() != null && command.reason().length() > 1000)
      throw new BookingException(BookingErrorCode.VALIDATION_FAILED);
    if (booking.status() == Booking.Status.CONFIRMED) {
      long amount = payments.paidAmount(booking.id());
      if (!now.isBefore(cutoff(booking)) || amount <= 0)
        throw new BookingException(BookingErrorCode.BOOKING_NOT_CANCELLABLE);
      int refundPercent = resolveRefundPercent(booking, now);
      long refundAmount = Math.floorDiv(Math.multiplyExact(amount, refundPercent), 100);
      long feeAmount = Math.subtractExact(amount, refundAmount);
      if (command.expectedVersion() == null
          || command.expectedVersion() != booking.version()
          || command.expectedRefundAmount() == null
          || command.expectedRefundAmount() != refundAmount)
        throw new BookingException(
            BookingErrorCode.BOOKING_NOT_CANCELLABLE,
            "Thông tin hủy đơn đã thay đổi. Vui lòng tải lại và xác nhận số tiền hoàn.");
      var refund =
          refundAmount > 0
              ? payments.registerPaidCancellation(
                  booking.id(),
                  refundAmount,
                  command.reason() == null ? null : command.reason().trim(),
                  now)
              : new BookingCancellationPaymentPolicy.RefundSummary(0, "NOT_REQUIRED");
      inventory.release(booking, false);
      bookings.cancelConfirmed(
          booking.id(), now, command.customerId(), command.reason(), feeAmount, refund.amount());
      return new CancelBookingResult(
          "CANCELLED", booking.currency(), feeAmount, refund.amount(), refund.status());
    }
    if (booking.status() != Booking.Status.PENDING_PAYMENT
        && booking.status() != Booking.Status.CANCELLED
        && booking.status() != Booking.Status.EXPIRED)
      throw new BookingException(BookingErrorCode.BOOKING_NOT_CANCELLABLE);
    if (booking.status() == Booking.Status.CANCELLED
        || booking.status() == Booking.Status.EXPIRED) {
      var refund = payments.refundSummary(booking.id());
      if (refund != null && refund.amount() > 0)
        return new CancelBookingResult(
            booking.status().name(),
            booking.currency(),
            booking.cancellationFeeAmount(),
            refund.amount(),
            refund.status());
      if (booking.cancellationFeeAmount() > 0)
        return new CancelBookingResult(
            booking.status().name(),
            booking.currency(),
            booking.cancellationFeeAmount(),
            0L,
            "NOT_REQUIRED");
    }
    if (payments.hasPaymentRisk(booking.id(), now))
      throw new BookingException(BookingErrorCode.BOOKING_PAYMENT_IN_PROGRESS);
    if (booking.status() == Booking.Status.CANCELLED || booking.status() == Booking.Status.EXPIRED)
      return new CancelBookingResult(booking.status().name(), booking.currency());
    var target =
        booking.expiresAt() != null && !booking.expiresAt().isAfter(now)
            ? Booking.Status.EXPIRED
            : Booking.Status.CANCELLED;
    inventory.release(booking, target == Booking.Status.EXPIRED);
    bookings.cancelPending(booking.id(), target, now, command.customerId());
    return new CancelBookingResult(target.name(), booking.currency());
  }
}
