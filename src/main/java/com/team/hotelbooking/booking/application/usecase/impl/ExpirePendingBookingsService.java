package com.team.hotelbooking.booking.application.usecase.impl;

import com.team.hotelbooking.booking.BookingCancellationPaymentPolicy;
import com.team.hotelbooking.booking.application.port.BookingInventoryPort;
import com.team.hotelbooking.booking.domain.model.Booking;
import com.team.hotelbooking.booking.domain.repository.BookingRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Transitions overdue PENDING_PAYMENT bookings to EXPIRED and releases their held inventory. Each
 * booking is processed inside its own transaction while holding its pessimistic lock.
 */
public class ExpirePendingBookingsService {
  private static final Logger log = LoggerFactory.getLogger(ExpirePendingBookingsService.class);

  private final BookingRepository bookings;
  private final BookingInventoryPort inventory;
  private final BookingCancellationPaymentPolicy payments;
  private final Clock clock;
  private final TransactionTemplate readTx;
  private final TransactionTemplate writeTx;

  public ExpirePendingBookingsService(
      BookingRepository bookings,
      BookingInventoryPort inventory,
      BookingCancellationPaymentPolicy payments,
      Clock clock,
      PlatformTransactionManager transactionManager) {
    this.bookings = bookings;
    this.inventory = inventory;
    this.payments = payments;
    this.clock = clock;
    this.readTx = new TransactionTemplate(transactionManager);
    this.readTx.setReadOnly(true);
    this.writeTx = new TransactionTemplate(transactionManager);
  }

  public int expireDue(int batchSize) {
    if (batchSize <= 0) {
      return 0;
    }
    List<UUID> candidateIds =
        readTx.execute(status -> bookings.findExpiredPendingBookingIds(clock.instant(), batchSize));
    if (candidateIds == null || candidateIds.isEmpty()) {
      return 0;
    }
    int expired = 0;
    for (UUID bookingId : candidateIds) {
      try {
        if (Boolean.TRUE.equals(writeTx.execute(status -> expireOne(bookingId)))) {
          expired++;
        }
      } catch (RuntimeException exception) {
        log.warn("Failed to expire overdue pending booking {}", bookingId, exception);
      }
    }
    return expired;
  }

  private boolean expireOne(UUID bookingId) {
    var locked = bookings.lockById(bookingId);
    if (locked.isEmpty()) {
      return false;
    }
    Booking booking = locked.get();
    Instant now = clock.instant();
    if (booking.status() != Booking.Status.PENDING_PAYMENT
        || booking.expiresAt() == null
        || booking.expiresAt().isAfter(now)
        || payments.hasPaymentRisk(bookingId, now)) {
      return false;
    }
    inventory.release(booking, true);
    bookings.cancelPending(bookingId, Booking.Status.EXPIRED, now, null);
    return true;
  }
}
