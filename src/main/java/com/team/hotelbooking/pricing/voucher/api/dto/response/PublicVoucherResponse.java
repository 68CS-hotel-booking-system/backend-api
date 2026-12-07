package com.team.hotelbooking.pricing.voucher.api.dto.response;

import com.team.hotelbooking.pricing.voucher.application.result.VoucherResult;
import java.time.Instant;
import java.util.UUID;

public record PublicVoucherResponse(
    UUID id,
    String code,
    String name,
    String discountType,
    long discountValue,
    Long maxDiscountAmount,
    long minOrderAmount,
    Instant endsAt,
    long remainingUses) {
  public static PublicVoucherResponse from(VoucherResult v) {
    return new PublicVoucherResponse(
        v.id(),
        v.code(),
        v.name(),
        v.discountType(),
        v.discountValue(),
        v.maxDiscountAmount(),
        v.minOrderAmount(),
        v.endsAt(),
        Math.max(0L, v.usageLimit() - v.occupiedUses()));
  }
}
