package com.team.hotelbooking.booking.domain.repository;

import com.team.hotelbooking.booking.domain.model.Booking;
import com.team.hotelbooking.shared.pagination.PageQuery;
import com.team.hotelbooking.shared.pagination.PageResult;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingRepository {

  Booking add(Booking booking);

  void cancelPending(UUID bookingId, Booking.Status status, Instant now, UUID actorId);

  void cancelConfirmed(UUID bookingId, Instant now, UUID actorId, String reason);

  default void cancelConfirmed(
      UUID bookingId,
      Instant now,
      UUID actorId,
      String reason,
      long cancellationFeeAmount,
      long refundAmountSnapshot) {
    cancelConfirmed(bookingId, now, actorId, reason);
  }

  Optional<Booking> findById(UUID bookingId);

  Optional<Booking> lockById(UUID bookingId);

  boolean confirmPayment(UUID bookingId, Instant now);

  void closePending(UUID bookingId, Booking.Status status, UUID actorId, Instant now);

  void cancelConfirmed(
      UUID bookingId, UUID actorId, String reason, boolean cancelledByHotel, Instant now);

  Optional<Booking> findByIdAndCustomerId(UUID bookingId, UUID customerId);

  Optional<Booking> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

  Optional<Booking> findByIdAndHotelId(UUID bookingId, UUID hotelId);

  PageResult<Booking> findByCustomerId(
      UUID customerId, Booking.Status status, PageQuery pagination);

  PageResult<Booking> findByHotelId(UUID hotelId, Booking.Status status, PageQuery pagination);

  List<UUID> findExpiredPendingBookingIds(Instant now, int limit);

  boolean updateStatus(UUID bookingId, Booking.Status status, Instant updatedAt);
}
