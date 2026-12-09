package com.team.hotelbooking.pricing.voucher.api.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Chuẩn hóa dữ liệu CreateVoucherRequest")
class CreateVoucherRequestTests {

  @Test
  @DisplayName("Chuẩn hóa in hoa mã voucher, loại giảm giá và cắt khoảng trắng tên")
  void shouldNormalizeVoucherCodeNameAndDiscountType() {
    // Given / When
    CreateVoucherRequest request =
        new CreateVoucherRequest(
            "  hn0115  ",
            "  Ưu đãi mùa đông  ",
            "  percent ",
            BigDecimal.TEN,
            BigDecimal.valueOf(200_000),
            BigDecimal.valueOf(500_000),
            Instant.parse("2026-12-01T00:00:00Z"),
            Instant.parse("2026-12-31T00:00:00Z"),
            BigDecimal.valueOf(100));

    // Then
    assertThat(request.code()).isEqualTo("HN0115");
    assertThat(request.name()).isEqualTo("Ưu đãi mùa đông");
    assertThat(request.discountType()).isEqualTo("PERCENT");
  }
}
