package com.team.hotelbooking.booking.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.team.hotelbooking.booking.domain.exception.BookingErrorCode;
import com.team.hotelbooking.booking.domain.exception.BookingException;
import com.team.hotelbooking.booking.domain.model.Booking.ContactSnapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("Quy tắc thông tin liên hệ đơn đặt phòng (ContactSnapshot)")
class BookingContactSnapshotTests {

  @Nested
  @DisplayName("ContactSnapshot.create")
  class CreateTests {

    @Test
    @DisplayName("Chấp nhận số điện thoại Việt Nam và quốc tế hợp lệ")
    void shouldAcceptValidPhoneNumbers() {
      // Given / When
      ContactSnapshot vnLocal =
          ContactSnapshot.create("Nguyễn Văn A", "a@example.com", "0901234567", "người ở");
      ContactSnapshot intl =
          ContactSnapshot.create("Nguyễn Văn B", "b@example.com", "+84901234567", "người ở");

      // Then
      assertThat(vnLocal.phone()).isEqualTo("0901234567");
      assertThat(intl.phone()).isEqualTo("+84901234567");
    }

    @Test
    @DisplayName("Từ chối số điện thoại quá ngắn hoặc sai định dạng như 12345")
    void shouldRejectInvalidPhoneNumberWhenFormatIsInvalid() {
      // Given / When / Then
      assertThatThrownBy(
              () -> ContactSnapshot.create("QA Customer", "qa@hotel.test", "12345", "người ở"))
          .isInstanceOf(BookingException.class)
          .extracting(ex -> ((BookingException) ex).code())
          .isEqualTo(BookingErrorCode.VALIDATION_FAILED);

      assertThatThrownBy(
              () -> ContactSnapshot.create("QA Customer", "qa@hotel.test", "abc1234567", "người ở"))
          .isInstanceOf(BookingException.class)
          .extracting(ex -> ((BookingException) ex).code())
          .isEqualTo(BookingErrorCode.VALIDATION_FAILED);
    }
  }
}
