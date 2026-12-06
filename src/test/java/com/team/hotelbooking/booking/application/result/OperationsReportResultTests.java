package com.team.hotelbooking.booking.application.result;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("Các chỉ số báo cáo vận hành: occupancy, ADR và RevPAR")
class OperationsReportResultTests {
  @ParameterizedTest(name = "{0} đêm bán / {1} đêm khả dụng → {2}")
  @CsvSource(
      value = {"3,62,0.0484", "0,0,NULL"},
      nullValues = "NULL")
  @DisplayName("Occupancy làm tròn bốn chữ số và không tính khi không có công suất")
  void shouldCalculateOccupancyWhenRoomNightsAreKnown(long sold, long available, Double expected) {
    // When
    Double rate = OperationsReportResult.occupancyRate(sold, available);

    // Then
    assertThat(rate).isEqualTo(expected);
  }

  @ParameterizedTest(name = "{0} doanh thu / {1} đêm bán → {2}")
  @CsvSource(
      value = {"1800000,3,600000", "0,0,NULL"},
      nullValues = "NULL")
  @DisplayName("ADR dùng số đêm bán và không tính khi chưa bán đêm nào")
  void shouldCalculateAdrWhenSoldRoomNightsAreKnown(long revenue, long sold, Long expected) {
    // When
    Long adr = OperationsReportResult.adr(revenue, sold);

    // Then
    assertThat(adr).isEqualTo(expected);
  }

  @ParameterizedTest(name = "{0} doanh thu / {1} đêm khả dụng → {2}")
  @CsvSource(
      value = {"1800000,62,29032", "0,0,NULL"},
      nullValues = "NULL")
  @DisplayName("RevPAR dùng số đêm khả dụng và không tính khi không có công suất")
  void shouldCalculateRevparWhenAvailableRoomNightsAreKnown(
      long revenue, long available, Long expected) {
    // When
    Long revpar = OperationsReportResult.revpar(revenue, available);

    // Then
    assertThat(revpar).isEqualTo(expected);
  }
}
