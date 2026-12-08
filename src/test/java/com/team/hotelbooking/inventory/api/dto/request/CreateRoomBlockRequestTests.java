package com.team.hotelbooking.inventory.api.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Chuẩn hóa lý do chặn phòng trong CreateRoomBlockRequest")
class CreateRoomBlockRequestTests {

  @Test
  @DisplayName("Cắt khoảng trắng thừa ở lý do chặn phòng")
  void shouldTrimRoomBlockReason() {
    // Given / When
    CreateRoomBlockRequest request =
        new CreateRoomBlockRequest(
            UUID.randomUUID(),
            LocalDate.of(2026, 12, 24),
            LocalDate.of(2026, 12, 25),
            "  Bảo trì hệ thống điều hòa  ");

    // Then
    assertThat(request.reason()).isEqualTo("Bảo trì hệ thống điều hòa");
  }
}
