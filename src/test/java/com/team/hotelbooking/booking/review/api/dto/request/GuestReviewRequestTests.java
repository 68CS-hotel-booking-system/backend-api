package com.team.hotelbooking.booking.review.api.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Chuẩn hóa nội dung đánh giá và phản hồi khách sạn")
class GuestReviewRequestTests {

  @Test
  @DisplayName("Cắt khoảng trắng thừa trong SubmitGuestReviewRequest và ReplyGuestReviewRequest")
  void shouldTrimReviewAndReplyContent() {
    // Given / When
    SubmitGuestReviewRequest review =
        new SubmitGuestReviewRequest(
            BigDecimal.valueOf(5), "  Phòng sạch sẽ, nhân viên nhiệt tình.  ");
    ReplyGuestReviewRequest reply =
        new ReplyGuestReviewRequest("  Cảm ơn quý khách đã lưu trú!  ", 0L);

    // Then
    assertThat(review.content()).isEqualTo("Phòng sạch sẽ, nhân viên nhiệt tình.");
    assertThat(reply.content()).isEqualTo("Cảm ơn quý khách đã lưu trú!");
  }
}
