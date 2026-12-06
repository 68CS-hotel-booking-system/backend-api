package com.team.hotelbooking.shared.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.team.hotelbooking.shared.pagination.PageResult;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Phân trang HTTP và bảo vệ nội dung khỏi thay đổi ngoài ý muốn")
class PageResponseTests {

  @Test
  @DisplayName("Trang HTTP giữ nội dung và thông tin phân trang của kết quả ứng dụng")
  void shouldPreservePageMetadataWhenBuildingHttpResponse() {
    // Given
    PageResult<String> source =
        new PageResult<>(List.of("hotel-3", "hotel-4"), 1, 2, 7, 4, false, false);

    // When
    PageResponse<String> response = PageResponse.from(source);

    // Then
    assertEquals(List.of("hotel-3", "hotel-4"), response.content());
    assertEquals(1, response.page());
    assertEquals(2, response.size());
    assertEquals(7, response.totalElements());
    assertEquals(4, response.totalPages());
    assertFalse(response.first());
    assertFalse(response.last());
  }

  @Test
  @DisplayName("Trang rỗng giữ kích thước yêu cầu và tổng bằng 0")
  void shouldReturnEmptyPageWhenNoRecordsMatch() {
    // Given
    PageResult<String> source = new PageResult<>(List.of(), 0, 10, 0, 0, true, true);

    // When
    PageResponse<String> response = PageResponse.from(source);

    // Then
    assertTrue(response.content().isEmpty());
    assertEquals(10, response.size());
    assertEquals(0, response.totalElements());
    assertEquals(0, response.totalPages());
    assertTrue(response.first());
    assertTrue(response.last());
  }

  @Test
  @DisplayName("Sửa danh sách nguồn không làm thay đổi response đã tạo")
  void shouldKeepResponseContentWhenSourceListIsModified() {
    // Given
    List<String> content = new ArrayList<>(List.of("hotel-1"));
    PageResponse<String> response = new PageResponse<>(content, 0, 10, 1, 1, true, true);

    // When
    content.clear();

    // Then
    assertEquals(List.of("hotel-1"), response.content());
  }
}
