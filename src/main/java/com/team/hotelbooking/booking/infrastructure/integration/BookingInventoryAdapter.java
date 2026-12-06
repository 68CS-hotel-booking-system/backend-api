package com.team.hotelbooking.booking.infrastructure.integration;

import com.team.hotelbooking.booking.BookingRoomHoldGateway;
import com.team.hotelbooking.booking.BookingRoomHoldGateway.HoldItem;
import com.team.hotelbooking.booking.BookingRoomHoldGateway.HoldRequest;
import com.team.hotelbooking.booking.application.port.BookingInventoryPort;
import com.team.hotelbooking.booking.domain.model.Booking;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class BookingInventoryAdapter implements BookingInventoryPort {

  private final BookingRoomHoldGateway inventory;
  private final com.team.hotelbooking.pricing.VoucherDirectory vouchers;

  @Override
  public void release(Booking booking, boolean expired) {
    inventory.release(booking.id(), expired, booking.customerId());
    vouchers.release(booking.id());
  }

  @Override
  public boolean confirmIfHeld(Booking booking) {
    return inventory.confirmIfHeld(
        booking.id(),
        booking.hotelId(),
        booking.items().stream().map(Booking.BookingItem::roomTypeId).distinct().sorted().toList());
  }

  @Override
  public void release(UUID bookingId, boolean expired) {
    inventory.release(bookingId, expired);
  }

  @Override
  public void releaseConfirmed(UUID bookingId, UUID actorId, Instant now) {
    inventory.releaseConfirmed(bookingId, actorId, now);
  }

  @Override
  public void hold(Booking booking) {
    var items =
        booking.items().stream()
            .map(item -> new HoldItem(item.id(), item.roomTypeId(), item.quantity()))
            .toList();

    inventory.hold(
        new HoldRequest(
            booking.id(),
            booking.hotelId(),
            booking.checkIn(),
            booking.checkOut(),
            booking.expiresAt(),
            items));
  }
}
