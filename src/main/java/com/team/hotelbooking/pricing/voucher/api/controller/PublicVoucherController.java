package com.team.hotelbooking.pricing.voucher.api.controller;

import com.team.hotelbooking.pricing.voucher.api.dto.response.PublicVoucherResponse;
import com.team.hotelbooking.pricing.voucher.application.usecase.ListPublicHotelVouchersUseCase;
import com.team.hotelbooking.shared.web.ApiResponse;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/hotels/{hotelId}/vouchers")
public class PublicVoucherController {
  private final ListPublicHotelVouchersUseCase list;

  @GetMapping
  public ResponseEntity<ApiResponse<List<PublicVoucherResponse>>> list(
      @PathVariable("hotelId") UUID hotelId) {
    var items = list.execute(hotelId).stream().map(PublicVoucherResponse::from).toList();
    return ResponseEntity.ok()
        .header("Cache-Control", "no-store")
        .body(ApiResponse.success("Danh sách mã giảm giá đang áp dụng.", items));
  }
}
