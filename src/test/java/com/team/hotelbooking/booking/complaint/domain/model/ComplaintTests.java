package com.team.hotelbooking.booking.complaint.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.team.hotelbooking.booking.complaint.domain.exception.ComplaintErrorCode;
import com.team.hotelbooking.booking.complaint.domain.exception.ComplaintException;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayName("Quy tắc tạo khiếu nại (BK-21)")
class ComplaintTests {

  private static final Instant NOW = Instant.parse("2026-11-10T03:00:00Z");

  private static Complaint submit(Complaint.Category category, String content) {
    return Complaint.submit(
        UUID.randomUUID(),
        UUID.randomUUID(),
        UUID.randomUUID(),
        UUID.randomUUID(),
        category,
        content,
        NOW);
  }

  private static ComplaintErrorCode codeOf(Throwable exception) {
    return ((ComplaintException) exception).code();
  }

  @Nested
  @DisplayName("Complaint.submit")
  class SubmitTests {

    @Test
    @DisplayName("Tạo ở OPEN, cắt khoảng trắng nội dung, version 0")
    void shouldCreateOpenComplaintWithTrimmedContent() {
      Complaint complaint = submit(Complaint.Category.ROOM_CONDITION, "  Phòng có mùi ẩm mốc.  ");

      assertThat(complaint.status()).isEqualTo(Complaint.Status.OPEN);
      assertThat(complaint.content()).isEqualTo("Phòng có mùi ẩm mốc.");
      assertThat(complaint.createdAt()).isEqualTo(NOW);
      assertThat(complaint.updatedAt()).isEqualTo(NOW);
      assertThat(complaint.version()).isZero();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource(
        "com.team.hotelbooking.booking.complaint.domain.model.ComplaintTests#invalidComplaints")
    @DisplayName("Từng trường khiếu nại sai được từ chối độc lập")
    void shouldRejectComplaintWhenRequiredInputIsInvalid(
        String scenario, Complaint.Category category, String content) {
      // When / Then
      assertThatThrownBy(() -> submit(category, content))
          .isInstanceOfSatisfying(
              ComplaintException.class,
              error -> assertThat(error.code()).isEqualTo(ComplaintErrorCode.VALIDATION_FAILED));
    }

    @Test
    @DisplayName("OTHER cần tối thiểu 20 ký tự sau khi cắt khoảng trắng")
    void shouldRequireTwentyCharactersWhenCategoryIsOther() {
      assertThatThrownBy(() -> submit(Complaint.Category.OTHER, "  quá ngắn  "))
          .satisfies(ex -> assertThat(codeOf(ex)).isEqualTo(ComplaintErrorCode.VALIDATION_FAILED));
      assertThat(submit(Complaint.Category.OTHER, "a".repeat(20)).content()).hasSize(20);
    }
  }

  private static Stream<Arguments> invalidComplaints() {
    return Stream.of(
        Arguments.of("Nội dung rỗng", Complaint.Category.BILLING, "   "),
        Arguments.of("Vượt 2000 ký tự", Complaint.Category.BILLING, "a".repeat(2001)),
        Arguments.of("Thiếu loại khiếu nại", null, "Nội dung"));
  }
}
