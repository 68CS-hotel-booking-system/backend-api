package com.team.hotelbooking.booking.api.controller;

import com.team.hotelbooking.booking.api.dto.request.QuoteVoucherRequest;
import com.team.hotelbooking.booking.api.dto.response.VoucherQuoteResponse;
import com.team.hotelbooking.booking.application.usecase.QuoteVoucherUseCase;
import com.team.hotelbooking.shared.web.ApiResponse;
import jakarta.validation.Valid;
import java.security.Principal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/bookings")
@RequiredArgsConstructor
public class BookingCheckoutController {

  private final QuoteVoucherUseCase quoteVoucherUseCase;

  @PostMapping("/voucher-quote")
  public ResponseEntity<ApiResponse<VoucherQuoteResponse>> quoteVoucher(
      @Valid @RequestBody QuoteVoucherRequest request, Principal principal) {
    var result =
        quoteVoucherUseCase.execute(
            UUID.fromString(principal.getName()), request.voucherCode(), request.toCriteria());
    return ResponseEntity.ok()
        .header("Cache-Control", "no-store")
        .body(
            ApiResponse.success("Báo giá voucher thành công.", VoucherQuoteResponse.from(result)));
  }
}
