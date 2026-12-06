package com.team.hotelbooking.booking.application.usecase.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.team.hotelbooking.booking.application.command.GetOperationsReportQuery;
import com.team.hotelbooking.booking.application.port.BookingIdentityPort;
import com.team.hotelbooking.booking.application.port.BookingIdentityPort.AccountSnapshot;
import com.team.hotelbooking.booking.application.port.OperationsReportPort;
import com.team.hotelbooking.booking.application.result.OperationsReportResult.ScopeHotel;
import com.team.hotelbooking.booking.domain.exception.BookingErrorCode;
import com.team.hotelbooking.booking.domain.exception.BookingException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("Báo cáo vận hành: khoảng ngày và phạm vi khách sạn")
class GetOperationsReportServiceTests {
  private static final UUID OWNER = UUID.fromString("ba000000-0000-4000-8000-000000000001");
  private static final UUID HOTEL = UUID.fromString("ba000000-0000-4000-8000-000000000002");
  @Mock private BookingIdentityPort accounts;
  @Mock private OperationsReportPort reports;
  private GetOperationsReportService service;

  @BeforeEach
  void setUp() {
    service = new GetOperationsReportService(accounts, reports);
  }

  @Test
  @DisplayName("Owner chưa có khách sạn vẫn nhận đủ các tháng với số liệu rỗng")
  void shouldReturnEmptyMonthSeriesWhenOwnerHasNoHotels() {
    // Given
    givenActor("HOTEL_OWNER");
    given(reports.findScopeHotels(OWNER)).willReturn(List.of());

    // When
    var result =
        service.execute(
            new GetOperationsReportQuery(
                OWNER, null, LocalDate.of(2027, 1, 15), LocalDate.of(2027, 3, 10)));

    // Then
    assertThat(result.currency()).isEqualTo("VND");
    assertThat(result.totals().availableRoomNights()).isZero();
    assertThat(result.totals().occupancyRate()).isNull();
    assertThat(result.totals().adr()).isNull();
    assertThat(result.totals().revpar()).isNull();
    assertThat(result.months())
        .extracting("month")
        .containsExactly("2027-01", "2027-02", "2027-03");
    verify(reports, never()).loadReport(any(), any(), any(), anyList(), anyList());
  }

  @ParameterizedTest(name = "Từ {0} đến {1}")
  @CsvSource({"2027-04-01,2027-03-01", "2026-01-01,2027-03-01"})
  @DisplayName("Ngày đảo ngược hoặc khoảng vượt giới hạn bị từ chối trước khi đọc báo cáo")
  void shouldRejectReportWhenDateRangeIsInvalid(LocalDate from, LocalDate to) {
    // Given
    givenActor("HOTEL_OWNER");

    // When / Then
    assertThatThrownBy(() -> service.execute(new GetOperationsReportQuery(OWNER, null, from, to)))
        .isInstanceOfSatisfying(
            BookingException.class,
            error -> assertThat(error.code()).isEqualTo(BookingErrorCode.INVALID_DATE_RANGE));
    verifyNoInteractions(reports);
  }

  @Test
  @DisplayName("Không trả báo cáo của khách sạn ngoài phạm vi Owner")
  void shouldHideHotelWhenItIsOutsideOwnersScope() {
    // Given
    givenActor("HOTEL_OWNER");
    given(reports.findScopeHotels(OWNER)).willReturn(List.of(new ScopeHotel(HOTEL, "Khách sạn A")));
    UUID foreignHotel = UUID.fromString("ba000000-0000-4000-8000-000000000003");

    // When / Then
    assertThatThrownBy(
            () ->
                service.execute(
                    new GetOperationsReportQuery(
                        OWNER, foreignHotel, LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 31))))
        .isInstanceOfSatisfying(
            BookingException.class,
            error -> assertThat(error.code()).isEqualTo(BookingErrorCode.HOTEL_NOT_FOUND));
    verify(reports, never()).loadReport(any(), any(), any(), anyList(), anyList());
  }

  @Test
  @DisplayName("Khách hàng không được đọc báo cáo vận hành")
  void shouldRejectReportWhenActorIsCustomer() {
    // Given
    givenActor("CUSTOMER");

    // When / Then
    assertThatThrownBy(
            () ->
                service.execute(
                    new GetOperationsReportQuery(
                        OWNER, null, LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 31))))
        .isInstanceOfSatisfying(
            BookingException.class,
            error -> assertThat(error.code()).isEqualTo(BookingErrorCode.ACCESS_DENIED));
    verifyNoInteractions(reports);
  }

  private void givenActor(String role) {
    given(accounts.findById(OWNER))
        .willReturn(
            Optional.of(
                new AccountSnapshot(
                    OWNER, "Người dùng", "report@example.com", true, true, Set.of(role))));
  }
}
