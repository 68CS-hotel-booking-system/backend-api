package com.team.hotelbooking.pricing.voucher.application.usecase;

import com.team.hotelbooking.pricing.voucher.application.result.VoucherResult;
import java.util.List;
import java.util.UUID;

@FunctionalInterface
public interface ListPublicHotelVouchersUseCase {
  List<VoucherResult> execute(UUID hotelId);
}
