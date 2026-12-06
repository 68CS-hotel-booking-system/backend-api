package com.team.hotelbooking.payment.application.usecase.impl;

import com.team.hotelbooking.payment.application.command.*;
import com.team.hotelbooking.payment.application.port.RefundAccessPort;
import com.team.hotelbooking.payment.application.port.VnpayGateway;
import com.team.hotelbooking.payment.application.result.RefundResult;
import com.team.hotelbooking.payment.application.usecase.*;
import com.team.hotelbooking.payment.domain.exception.*;
import com.team.hotelbooking.payment.domain.model.*;
import com.team.hotelbooking.payment.domain.repository.RefundRepository;
import com.team.hotelbooking.shared.pagination.PageResult;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.*;

public final class RefundService
    implements ListRefundsUseCase,
        GetRefundUseCase,
        ProcessRefundUseCase,
        ProcessVnpayRefundUseCase {
  private final RefundRepository refunds;
  private final RefundAccessPort access;
  private final Clock clock;
  private final int maxSize;
  private final VnpayGateway vnpayGateway;

  public RefundService(
      RefundRepository refunds, RefundAccessPort access, Clock clock, int maxSize) {
    this(refunds, access, clock, maxSize, null);
  }

  public RefundService(
      RefundRepository refunds,
      RefundAccessPort access,
      Clock clock,
      int maxSize,
      VnpayGateway vnpayGateway) {
    this.refunds = refunds;
    this.access = access;
    this.clock = clock;
    this.maxSize = maxSize;
    this.vnpayGateway = vnpayGateway;
  }

  private boolean canTriggerVnpay(Refund r, boolean canProcess) {
    return canProcess
        && r.status() != Refund.Status.COMPLETED
        && r.originalTransactionNo() != null
        && !r.originalTransactionNo().isBlank()
        && r.originalPaidAt() != null
        && vnpayGateway != null
        && vnpayGateway.enabled();
  }

  private RefundAccessPort.Viewer viewer(UUID id, boolean management) {
    if (id == null) throw new FinanceException(FinanceErrorCode.ACCESS_DENIED);
    return access
        .viewer(id)
        .filter(v -> v.active() && v.verified() && (!management || v.admin() || v.owner()))
        .orElseThrow(() -> new FinanceException(FinanceErrorCode.ACCESS_DENIED));
  }

  private void requireScope(Refund r, UUID actorId, boolean management, RefundAccessPort.Viewer v) {
    if (management
        ? !v.admin() && !access.hotels(actorId).containsKey(r.hotelId())
        : !actorId.equals(r.customerId()))
      throw new FinanceException(FinanceErrorCode.REFUND_NOT_FOUND);
  }

  public PageResult<RefundResult> execute(ListRefundsQuery q) {
    if (q == null
        || q.pagination() == null
        || q.pagination().page() < 0
        || q.pagination().size() < 1
        || q.pagination().size() > maxSize
        || q.keyword() != null && q.keyword().length() > 100)
      throw new FinanceException(FinanceErrorCode.INVALID_REFUND);
    var v = viewer(q.actorId(), q.management());
    var hotels = access.hotels(q.management() && !v.admin() ? q.actorId() : null);
    Set<UUID> scope = q.management() && !v.admin() ? hotels.keySet() : null;
    return refunds
        .list(
            q.management() ? null : q.actorId(),
            scope,
            q.status(),
            q.bookingId(),
            q.keyword() == null ? "" : q.keyword().trim(),
            q.pagination())
        .map(
            r ->
                RefundResult.from(
                    r,
                    hotels.getOrDefault(r.hotelId(), "Khách sạn"),
                    q.management() && v.admin(),
                    canTriggerVnpay(r, q.management() && v.admin()),
                    List.of()));
  }

  public RefundResult execute(GetRefundQuery q) {
    if (q == null || q.refundId() == null)
      throw new FinanceException(FinanceErrorCode.INVALID_REFUND);
    var v = viewer(q.actorId(), q.management());
    var r =
        refunds
            .findById(q.refundId())
            .orElseThrow(() -> new FinanceException(FinanceErrorCode.REFUND_NOT_FOUND));
    requireScope(r, q.actorId(), q.management(), v);
    boolean canAdminProcess = q.management() && v.admin();
    return RefundResult.from(
        r,
        access.hotels(null).getOrDefault(r.hotelId(), "Khách sạn"),
        canAdminProcess,
        canTriggerVnpay(r, canAdminProcess),
        refunds.history(r.id()));
  }

  public RefundResult execute(ProcessRefundCommand q) {
    if (q == null || q.refundId() == null || q.expectedVersion() == null || q.expectedVersion() < 0)
      throw new FinanceException(FinanceErrorCode.INVALID_REFUND);
    var v = viewer(q.actorId(), true);
    if (!v.admin()) throw new FinanceException(FinanceErrorCode.ACCESS_DENIED);
    var r =
        refunds
            .findById(q.refundId())
            .orElseThrow(() -> new FinanceException(FinanceErrorCode.REFUND_NOT_FOUND));
    if (r.version() != q.expectedVersion())
      throw new FinanceException(FinanceErrorCode.REFUND_VERSION_CONFLICT);
    var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var changed = r.process(q.status(), q.reference(), q.note(), now);
    var action =
        new RefundAction(
            UUID.randomUUID(),
            r.id(),
            q.actorId(),
            r.status(),
            changed.status(),
            changed.note(),
            changed.settlementReference(),
            now,
            changed.version());
    if (!refunds.update(changed, r.version(), action))
      throw new FinanceException(FinanceErrorCode.REFUND_VERSION_CONFLICT);
    return RefundResult.from(
        changed,
        access.hotels(null).getOrDefault(r.hotelId(), "Khách sạn"),
        true,
        canTriggerVnpay(changed, true),
        refunds.history(r.id()));
  }

  public VnpayRefundPreparation prepareVnpayRefund(ProcessVnpayRefundCommand q) {
    if (q == null || q.refundId() == null || q.expectedVersion() == null || q.expectedVersion() < 0)
      throw new FinanceException(FinanceErrorCode.INVALID_REFUND);
    String note =
        q.note() == null || q.note().isBlank() ? "Đã hoàn tiền về VNPay ban đầu." : q.note().trim();
    if (note.length() > 1000) throw new FinanceException(FinanceErrorCode.INVALID_REFUND);
    var v = viewer(q.actorId(), true);
    if (!v.admin()) throw new FinanceException(FinanceErrorCode.ACCESS_DENIED);
    if (vnpayGateway == null || !vnpayGateway.enabled()) {
      throw new FinanceException(FinanceErrorCode.PAYMENT_UNAVAILABLE);
    }
    var r =
        refunds
            .findById(q.refundId())
            .orElseThrow(() -> new FinanceException(FinanceErrorCode.REFUND_NOT_FOUND));
    if (r.version() != q.expectedVersion())
      throw new FinanceException(FinanceErrorCode.REFUND_VERSION_CONFLICT);
    if (r.status() == Refund.Status.COMPLETED)
      throw new FinanceException(FinanceErrorCode.INVALID_REFUND_TRANSITION);
    if (r.originalTransactionNo() == null
        || r.originalTransactionNo().isBlank()
        || r.originalPaidAt() == null) {
      throw new FinanceException(
          FinanceErrorCode.INVALID_REFUND,
          "Thiếu mã giao dịch VNPay gốc để gửi lệnh hoàn tự động. Vui lòng đối soát thủ công.");
    }
    boolean partial =
        access.originalPaymentAmount(r.paymentId()).map(orig -> r.amount() < orig).orElse(false);
    return new VnpayRefundPreparation(r, partial, note);
  }

  public RefundResult completePreparedVnpayRefund(
      UUID actorId, UUID refundId, long expectedVersion, String reference, String note) {
    var r =
        refunds
            .findById(refundId)
            .orElseThrow(() -> new FinanceException(FinanceErrorCode.REFUND_NOT_FOUND));
    if (r.version() != expectedVersion)
      throw new FinanceException(FinanceErrorCode.REFUND_VERSION_CONFLICT);
    var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var changed = r.completeViaVnpay(reference, note, now);
    var action =
        new RefundAction(
            UUID.randomUUID(),
            r.id(),
            actorId,
            r.status(),
            changed.status(),
            changed.note(),
            changed.settlementReference(),
            now,
            changed.version());
    if (!refunds.update(changed, r.version(), action))
      throw new FinanceException(FinanceErrorCode.REFUND_VERSION_CONFLICT);
    return RefundResult.from(
        changed,
        access.hotels(null).getOrDefault(r.hotelId(), "Khách sạn"),
        true,
        false,
        refunds.history(r.id()));
  }

  @Override
  public RefundResult execute(ProcessVnpayRefundCommand q) {
    var prep = prepareVnpayRefund(q);
    var r = prep.refund();
    var response =
        vnpayGateway.refund(
            new VnpayGateway.VnpayRefundRequest(
                r.paymentId(),
                r.amount(),
                prep.partial(),
                r.originalTransactionNo(),
                r.originalPaidAt(),
                q.actorId().toString(),
                clock.instant(),
                q.ipAddress(),
                "Hoan tien don " + r.bookingCode()));
    if (!response.success()) {
      throw new FinanceException(
          FinanceErrorCode.REFUND_GATEWAY_ERROR,
          "VNPAY từ chối lệnh hoàn tiền (mã "
              + response.responseCode()
              + "): "
              + response.message());
    }
    return completePreparedVnpayRefund(
        q.actorId(), r.id(), q.expectedVersion(), response.transactionNo(), prep.note());
  }

  public record VnpayRefundPreparation(Refund refund, boolean partial, String note) {}
}
