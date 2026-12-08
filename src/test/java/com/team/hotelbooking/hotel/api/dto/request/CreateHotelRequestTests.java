package com.team.hotelbooking.hotel.api.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Chuẩn hóa thông tin cơ bản và liên hệ trong CreateHotelRequest")
class CreateHotelRequestTests {

  @Test
  @DisplayName("Cắt khoảng trắng thừa ở tên, địa chỉ, mô tả và kiểm tra điều kiện liên hệ")
  void shouldTrimFieldsAndValidateContactPresence() {
    // Given / When
    CreateHotelRequest withContact =
        new CreateHotelRequest(
            null,
            UUID.randomUUID(),
            "  Khách sạn Hồ Gươm  ",
            "  Gần trung tâm  ",
            "  12 Hàng Bạc  ",
            "  +84901234567  ",
            "   ",
            new BigDecimal("21.034000"),
            new BigDecimal("105.852000"),
            (short) 4,
            LocalTime.of(14, 0),
            LocalTime.of(12, 0));

    CreateHotelRequest missingContact =
        new CreateHotelRequest(
            null,
            UUID.randomUUID(),
            "Khách sạn A",
            null,
            "12 Hàng Bạc",
            "  ",
            "  ",
            null,
            null,
            (short) 3,
            LocalTime.of(14, 0),
            LocalTime.of(12, 0));

    // Then
    assertThat(withContact.name()).isEqualTo("Khách sạn Hồ Gươm");
    assertThat(withContact.description()).isEqualTo("Gần trung tâm");
    assertThat(withContact.address()).isEqualTo("12 Hàng Bạc");
    assertThat(withContact.contactPhone()).isEqualTo("+84901234567");
    assertThat(withContact.contactEmail()).isNull();
    assertThat(withContact.isContactProvided()).isTrue();
    assertThat(missingContact.isContactProvided()).isFalse();
  }
}
