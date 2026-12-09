package com.team.hotelbooking.inventory.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.BDDMockito.given;

import com.team.hotelbooking.inventory.application.command.CheckAvailabilityQuery;
import com.team.hotelbooking.inventory.application.port.HotelCatalogPort;
import com.team.hotelbooking.inventory.application.port.InventoryQueryPort;
import com.team.hotelbooking.inventory.application.port.RoomPricingPort;
import com.team.hotelbooking.inventory.application.result.CheckAvailabilityResult;
import com.team.hotelbooking.inventory.domain.exception.InventoryErrorCode;
import com.team.hotelbooking.inventory.domain.exception.InventoryException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("Dịch vụ tra cứu phòng trống")
class CheckAvailabilityServiceTests {

  @Mock private HotelCatalogPort hotelCatalogPort;
  @Mock private InventoryQueryPort inventoryQueryPort;
  @Mock private RoomPricingPort roomPricingPort;

  private Clock clock;
  private CheckAvailabilityService service;

  @BeforeEach
  void setUp() {
    clock = Clock.fixed(Instant.parse("2026-11-04T00:00:00Z"), ZoneOffset.UTC);
    service =
        new CheckAvailabilityService(hotelCatalogPort, inventoryQueryPort, roomPricingPort, clock);
  }

  @Nested
  @DisplayName("CheckAvailabilityUseCase.execute")
  class ExecuteTests {

    @ParameterizedTest
    @CsvSource({"-1,1,0", "0,1,0", "2,1,0", "1,0,0", "1,1,-1"})
    @DisplayName("Từ chối số phòng khác một hoặc số khách không hợp lệ khi gọi use case trực tiếp")
    void shouldRejectAvailabilityWhenRoomOrGuestCountsAreInvalid(
        int quantity, int adults, int children) {
      // Given
      LocalDate checkIn = LocalDate.now(clock).plusDays(1);
      var query =
          new CheckAvailabilityQuery(
              UUID.randomUUID(), checkIn, checkIn.plusDays(2), adults, children, quantity);

      // When
      InventoryException error =
          assertThrows(InventoryException.class, () -> service.execute(query));

      // Then
      assertEquals(InventoryErrorCode.INVALID_SEARCH_CRITERIA, error.code());
      org.mockito.Mockito.verifyNoInteractions(
          hotelCatalogPort, inventoryQueryPort, roomPricingPort);
    }

    @ParameterizedTest
    @CsvSource({"3,0", "1,2", "2,2"})
    @DisplayName("Lọc hạng phòng vượt giới hạn người lớn, trẻ em hoặc tổng số khách")
    void shouldExcludeRoomTypeWhenGuestCountsExceedSingleRoomCapacity(int adults, int children) {
      // Given
      UUID hotelId = UUID.randomUUID();
      LocalDate checkIn = LocalDate.now(clock).plusDays(1);
      given(hotelCatalogPort.findHotelSummary(hotelId))
          .willReturn(Optional.of(new HotelCatalogPort.HotelSummary(hotelId, true, false)));
      given(hotelCatalogPort.findActiveRoomTypes(hotelId))
          .willReturn(
              List.of(
                  new HotelCatalogPort.RoomTypeSummary(
                      UUID.randomUUID(), "Deluxe", 3, 2, 1, 1_000_000L)));

      // When
      var result =
          service.execute(
              new CheckAvailabilityQuery(
                  hotelId, checkIn, checkIn.plusDays(2), adults, children, 1));

      // Then
      assertThat(result.roomTypes()).isEmpty();
      org.mockito.Mockito.verifyNoInteractions(inventoryQueryPort, roomPricingPort);
    }

    @Test
    @DisplayName("Mặc định tra một phòng cho một người lớn khi không truyền tham số tùy chọn")
    void shouldUseSingleRoomDefaultsWhenOptionalCountsAreOmitted() {
      // Given
      UUID hotelId = UUID.randomUUID();
      UUID roomTypeId = UUID.randomUUID();
      LocalDate checkIn = LocalDate.now(clock).plusDays(1);
      LocalDate checkOut = checkIn.plusDays(2);
      given(hotelCatalogPort.findHotelSummary(hotelId))
          .willReturn(Optional.of(new HotelCatalogPort.HotelSummary(hotelId, true, false)));
      given(hotelCatalogPort.findActiveRoomTypes(hotelId))
          .willReturn(
              List.of(
                  new HotelCatalogPort.RoomTypeSummary(roomTypeId, "Deluxe", 3, 2, 1, 1_000_000L)));
      given(inventoryQueryPort.calculateAvailableQuantity(roomTypeId, checkIn, checkOut))
          .willReturn(4);
      given(roomPricingPort.getDailyRates(roomTypeId, checkIn, checkOut.minusDays(1)))
          .willReturn(Map.of());

      // When
      var result =
          service.execute(new CheckAvailabilityQuery(hotelId, checkIn, checkOut, null, null, null));

      // Then
      assertThat(result.roomTypes()).hasSize(1);
      assertThat(result.roomTypes().getFirst().availableQuantity()).isEqualTo(4);
      assertThat(result.roomTypes().getFirst().isAvailable()).isTrue();
      assertThat(result.roomTypes().getFirst().totalEstimatedPrice()).isEqualTo(2_000_000L);
    }

    @ParameterizedTest(name = "Nhận phòng hôm nay + {0}, trả phòng hôm nay + {1}")
    @CsvSource({"-1,1", "5,4"})
    @DisplayName("Ngày nhận trong quá khứ hoặc ngày trả trước ngày nhận đều bị từ chối")
    void shouldRejectAvailabilityWhenDateOrderIsInvalid(int checkInOffset, int checkOutOffset) {
      // Given
      UUID hotelId = UUID.randomUUID();
      LocalDate today = LocalDate.now(clock);
      var query =
          new CheckAvailabilityQuery(
              hotelId, today.plusDays(checkInOffset), today.plusDays(checkOutOffset), 2, 0, 1);

      // When / Then
      InventoryException error =
          assertThrows(InventoryException.class, () -> service.execute(query));
      assertEquals(InventoryErrorCode.INVALID_DATE_RANGE, error.code());
    }

    @Test
    @DisplayName("Ném lỗi khi thời gian lưu trú vượt quá 30 đêm")
    void shouldThrowWhenStayExceeds30Nights() {
      // Given
      UUID hotelId = UUID.randomUUID();
      LocalDate today = LocalDate.now(clock);

      // When & Then
      InventoryException error =
          assertThrows(
              InventoryException.class,
              () ->
                  service.execute(
                      new CheckAvailabilityQuery(
                          hotelId, today.plusDays(1), today.plusDays(33), 2, 0, 1)));
      assertEquals(InventoryErrorCode.MAX_STAY_EXCEEDED, error.code());
    }

    @ParameterizedTest(name = "Khách sạn có tồn tại nhưng bị tạm ngừng = {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("Không công khai tồn phòng của khách sạn thiếu hoặc tạm ngừng")
    void shouldHideAvailabilityWhenHotelIsMissingOrSuspended(boolean suspended) {
      // Given
      UUID hotelId = UUID.randomUUID();
      LocalDate today = LocalDate.now(clock);
      given(hotelCatalogPort.findHotelSummary(hotelId))
          .willReturn(
              suspended
                  ? Optional.of(new HotelCatalogPort.HotelSummary(hotelId, true, true))
                  : Optional.empty());

      // When / Then
      InventoryException error =
          assertThrows(
              InventoryException.class,
              () ->
                  service.execute(
                      new CheckAvailabilityQuery(
                          hotelId, today.plusDays(1), today.plusDays(3), 2, 0, 1)));
      assertEquals(InventoryErrorCode.HOTEL_NOT_FOUND, error.code());
    }

    @Test
    @DisplayName("Tính toán chính xác giá phòng kết hợp giá riêng và basePrice khi có phòng trống")
    void shouldCalculateAvailabilityAndPriceCorrectly() {
      // Given
      UUID hotelId = UUID.randomUUID();
      UUID roomTypeId = UUID.randomUUID();
      LocalDate today = LocalDate.now(clock);
      LocalDate checkIn = today.plusDays(10);
      LocalDate checkOut = today.plusDays(12); // 2 đêm

      given(hotelCatalogPort.findHotelSummary(hotelId))
          .willReturn(Optional.of(new HotelCatalogPort.HotelSummary(hotelId, true, false)));

      HotelCatalogPort.RoomTypeSummary rt =
          new HotelCatalogPort.RoomTypeSummary(
              roomTypeId, "Deluxe Ocean View", 4, 2, 2, 1_000_000L);
      given(hotelCatalogPort.findActiveRoomTypes(hotelId)).willReturn(List.of(rt));

      given(inventoryQueryPort.calculateAvailableQuantity(roomTypeId, checkIn, checkOut))
          .willReturn(2);

      given(roomPricingPort.getDailyRates(roomTypeId, checkIn, checkOut.minusDays(1)))
          .willReturn(Map.of(checkIn, 1_200_000L));

      // When
      CheckAvailabilityResult result =
          service.execute(new CheckAvailabilityQuery(hotelId, checkIn, checkOut, 2, 0, 1));

      // Then
      assertThat(result.hotelId()).isEqualTo(hotelId);
      assertThat(result.totalNights()).isEqualTo(2);
      assertThat(result.roomTypes()).hasSize(1);

      var roomTypeRes = result.roomTypes().get(0);
      assertThat(roomTypeRes.availableQuantity()).isEqualTo(2);
      assertThat(roomTypeRes.isAvailable()).isTrue();
      assertThat(roomTypeRes.totalEstimatedPrice()).isEqualTo(2_200_000L); // 1.2M + 1.0M
      assertThat(roomTypeRes.pricePerNight()).isEqualTo(1_100_000L);
    }

    @Test
    @DisplayName(
        "Đánh dấu không khả dụng và không bán khi có đêm thiếu giá hợp lệ và basePrice bằng 0 (PR-01, PR-02, HT-03)")
    void shouldMarkRoomTypeUnavailableWhenAnyNightLacksValidPositiveRate() {
      // Given
      UUID hotelId = UUID.randomUUID();
      UUID roomTypeId = UUID.randomUUID();
      LocalDate today = LocalDate.now(clock);
      LocalDate checkIn = today.plusDays(10);
      LocalDate checkOut = today.plusDays(12); // 2 đêm

      given(hotelCatalogPort.findHotelSummary(hotelId))
          .willReturn(Optional.of(new HotelCatalogPort.HotelSummary(hotelId, true, false)));

      HotelCatalogPort.RoomTypeSummary rt =
          new HotelCatalogPort.RoomTypeSummary(roomTypeId, "Standard Room", 2, 2, 0, 0L);
      given(hotelCatalogPort.findActiveRoomTypes(hotelId)).willReturn(List.of(rt));

      given(inventoryQueryPort.calculateAvailableQuantity(roomTypeId, checkIn, checkOut))
          .willReturn(3);

      // Chỉ có giá đêm đầu, đêm thứ hai rơi về basePrice = 0 -> không hợp lệ
      given(roomPricingPort.getDailyRates(roomTypeId, checkIn, checkOut.minusDays(1)))
          .willReturn(Map.of(checkIn, 800_000L));

      // When
      CheckAvailabilityResult result =
          service.execute(new CheckAvailabilityQuery(hotelId, checkIn, checkOut, 2, 0, 1));

      // Then
      assertThat(result.roomTypes()).hasSize(1);
      var roomTypeRes = result.roomTypes().get(0);
      assertThat(roomTypeRes.isAvailable()).isFalse();
      assertThat(roomTypeRes.availableQuantity()).isZero();
      assertThat(roomTypeRes.pricePerNight()).isNull();
      assertThat(roomTypeRes.totalEstimatedPrice()).isNull();
    }

    @Test
    @DisplayName("Từ chối kiểm tra phòng trống trong ngày từ 22:00 giờ Việt Nam")
    void shouldRejectSameDayAvailabilityAt2200Vn() {
      Clock afterCutoffClock = Clock.fixed(Instant.parse("2026-12-09T15:00:00Z"), ZoneOffset.UTC);
      CheckAvailabilityService afterCutoffService =
          new CheckAvailabilityService(
              hotelCatalogPort, inventoryQueryPort, roomPricingPort, afterCutoffClock);

      InventoryException error =
          assertThrows(
              InventoryException.class,
              () ->
                  afterCutoffService.execute(
                      new CheckAvailabilityQuery(
                          UUID.randomUUID(),
                          LocalDate.of(2026, 12, 9),
                          LocalDate.of(2026, 12, 10),
                          2,
                          0,
                          1)));
      assertEquals(InventoryErrorCode.INVALID_DATE_RANGE, error.code());
      assertThat(error.getMessage()).contains("22:00");
    }
  }
}
