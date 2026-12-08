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
      ContactSnapshot vnLandline =
          ContactSnapshot.create("Nguyễn Văn C", "c@example.com", "024 1234 5678", "người ở");
      ContactSnapshot intl =
          ContactSnapshot.create("Nguyễn Văn B", "b@example.com", "+84-901-234-567", "người ở");

      // Then
      assertThat(vnLocal.phone()).isEqualTo("0901234567");
      assertThat(vnLandline.phone()).isEqualTo("024 1234 5678");
      assertThat(intl.phone()).isEqualTo("+84-901-234-567");
    }

    @Test
    @DisplayName("Từ chối số điện thoại quá ngắn, quá dài hoặc sai định dạng")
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

      assertThatThrownBy(
              () ->
                  ContactSnapshot.create(
                      "QA Customer", "qa@hotel.test", "+849012345678901234567", "người ở"))
          .isInstanceOf(BookingException.class)
          .extracting(ex -> ((BookingException) ex).code())
          .isEqualTo(BookingErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("Từ chối họ tên rỗng hoặc email thiếu ký tự @")
    void shouldRejectInvalidNameOrEmail() {
      // Given / When / Then
      assertThatThrownBy(
              () -> ContactSnapshot.create("   ", "qa@hotel.test", "0901234567", "người đặt"))
          .isInstanceOf(BookingException.class)
          .extracting(ex -> ((BookingException) ex).code())
          .isEqualTo(BookingErrorCode.VALIDATION_FAILED);

      assertThatThrownBy(
              () ->
                  ContactSnapshot.create("QA Customer", "invalid-email", "0901234567", "người đặt"))
          .isInstanceOf(BookingException.class)
          .extracting(ex -> ((BookingException) ex).code())
          .isEqualTo(BookingErrorCode.VALIDATION_FAILED);
    }
  }
}
