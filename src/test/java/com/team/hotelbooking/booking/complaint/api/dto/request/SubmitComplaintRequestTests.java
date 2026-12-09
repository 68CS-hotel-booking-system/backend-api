package com.team.hotelbooking.booking.complaint.api.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import com.team.hotelbooking.booking.complaint.domain.model.Complaint;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Chuẩn hóa dữ liệu SubmitComplaintRequest")
class SubmitComplaintRequestTests {

  @Test
  @DisplayName("Cắt khoảng trắng thừa ở category và content")
  void shouldTrimCategoryAndContent() {
    // Given / When
    SubmitComplaintRequest request =
        new SubmitComplaintRequest("  ROOM_CONDITION  ", "  Phòng có mùi ẩm mốc.  ");

    // Then
    assertThat(request.category()).isEqualTo("ROOM_CONDITION");
    assertThat(request.categoryValue()).isEqualTo(Complaint.Category.ROOM_CONDITION);
    assertThat(request.content()).isEqualTo("Phòng có mùi ẩm mốc.");
  }
}
