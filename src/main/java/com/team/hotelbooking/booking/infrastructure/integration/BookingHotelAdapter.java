package com.team.hotelbooking.booking.infrastructure.integration;

import com.team.hotelbooking.booking.application.port.BookingHotelPort;
import com.team.hotelbooking.hotel.HotelDirectory;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class BookingHotelAdapter implements BookingHotelPort {

  private final HotelDirectory hotelDirectory;

  public BookingHotelAdapter(HotelDirectory hotelDirectory) {
    this.hotelDirectory = hotelDirectory;
  }

  @Override
  public Optional<HotelSnapshot> findById(UUID hotelId) {
    return hotelDirectory
        .findById(hotelId)
        .map(h -> new HotelSnapshot(h.id(), h.ownerId(), h.name(), h.active()));
  }

  @Override
  public boolean hasOperationalAccess(UUID hotelId, UUID actorId) {
    return hotelDirectory.hasManagementAccess(actorId, hotelId);
  }

  @Override
  public boolean canManageVouchers(UUID hotelId, UUID actorId, boolean admin) {
    return hotelDirectory
        .findManagementAccess(hotelId, actorId, admin)
        .map(
            access ->
                switch (access.level()) {
                  case ADMIN, OWNER, MANAGER -> true;
                  case RECEPTIONIST, NONE -> false;
                })
        .orElse(false);
  }
}
