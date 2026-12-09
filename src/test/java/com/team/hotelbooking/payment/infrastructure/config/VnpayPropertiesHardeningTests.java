package com.team.hotelbooking.payment.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Chuẩn hóa cấu hình và che bí mật trong VnpayProperties")
class VnpayPropertiesHardeningTests {

  @Test
  @DisplayName("Cắt khoảng trắng thừa ở URL/tmnCode và che hashSecret trong toString")
  void shouldTrimConfigValuesAndRedactHashSecret() {
    // Given / When
    VnpayProperties props =
        new VnpayProperties(
            true,
            "  TMN123  ",
            "super-secret-hash",
            "  https://sandbox.vnpayment.vn/paymentv2/vpcpay.html  ",
            "  http://localhost:5173/payment/return  ",
            "  ");

    // Then
    assertThat(props.tmnCode()).isEqualTo("TMN123");
    assertThat(props.paymentUrl()).isEqualTo("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html");
    assertThat(props.returnUrl()).isEqualTo("http://localhost:5173/payment/return");
    assertThat(props.apiUrl()).isEqualTo(VnpayProperties.DEFAULT_API_URL);
    assertThat(props.toString()).doesNotContain("super-secret-hash");
  }
}
