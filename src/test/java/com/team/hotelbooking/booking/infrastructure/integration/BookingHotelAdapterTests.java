package com.team.hotelbooking.booking.infrastructure.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.team.hotelbooking.hotel.HotelDirectory;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class BookingHotelAdapterTests {
  @ParameterizedTest
  @EnumSource(HotelDirectory.ManagementLevel.class)
  void shouldRestrictVoucherManagementToAdminOwnerAndManager(HotelDirectory.ManagementLevel level) {
    var directory = mock(HotelDirectory.class);
    var hotel = UUID.randomUUID();
    var actor = UUID.randomUUID();
    given(directory.findManagementAccess(hotel, actor, false))
        .willReturn(
            Optional.of(
                new HotelDirectory.ManagementAccessView(
                    level, HotelDirectory.HotelStatusView.ACTIVE)));

    assertThat(new BookingHotelAdapter(directory).canManageVouchers(hotel, actor, false))
        .isEqualTo(
            level == HotelDirectory.ManagementLevel.ADMIN
                || level == HotelDirectory.ManagementLevel.OWNER
                || level == HotelDirectory.ManagementLevel.MANAGER);
  }
}
