package com.team.hotelbooking.booking.application.usecase.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.team.hotelbooking.booking.BookingCancellationPaymentPolicy;
import com.team.hotelbooking.booking.application.port.BookingInventoryPort;
import com.team.hotelbooking.booking.domain.model.Booking;
import com.team.hotelbooking.booking.domain.repository.BookingRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

@ExtendWith(MockitoExtension.class)
class ExpirePendingBookingsServiceTests {
  private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

  @Mock private BookingRepository bookings;
  @Mock private BookingInventoryPort inventory;
  @Mock private BookingCancellationPaymentPolicy payments;
  @Mock private PlatformTransactionManager txManager;

  private ExpirePendingBookingsService service;

  @BeforeEach
  void setUp() {
    given(txManager.getTransaction(any())).willReturn(new SimpleTransactionStatus());
    service =
        new ExpirePendingBookingsService(
            bookings, inventory, payments, Clock.fixed(NOW, ZoneOffset.UTC), txManager);
  }

  @Test
  void shouldExpireOverduePendingBookingAndReleaseInventory() {
    UUID bookingId = UUID.randomUUID();
    Booking booking = mock(Booking.class);
    given(booking.status()).willReturn(Booking.Status.PENDING_PAYMENT);
    given(booking.expiresAt()).willReturn(NOW.minusSeconds(1));
    given(bookings.findExpiredPendingBookingIds(NOW, 10)).willReturn(List.of(bookingId));
    given(bookings.lockById(bookingId)).willReturn(Optional.of(booking));
    given(payments.hasPaymentRisk(bookingId, NOW)).willReturn(false);

    int expired = service.expireDue(10);

    assertThat(expired).isEqualTo(1);
    then(inventory).should().release(booking, true);
    then(bookings).should().cancelPending(bookingId, Booking.Status.EXPIRED, NOW, null);
  }

  @Test
  void shouldSkipWhenNotExpiredOrSucceededPaymentExists() {
    UUID futureId = UUID.randomUUID();
    UUID paidId = UUID.randomUUID();
    Booking futureBooking = mock(Booking.class);
    given(futureBooking.status()).willReturn(Booking.Status.PENDING_PAYMENT);
    given(futureBooking.expiresAt()).willReturn(NOW.plusSeconds(60));

    Booking paidBooking = mock(Booking.class);
    given(paidBooking.status()).willReturn(Booking.Status.PENDING_PAYMENT);
    given(paidBooking.expiresAt()).willReturn(NOW.minusSeconds(1));

    given(bookings.findExpiredPendingBookingIds(NOW, 10)).willReturn(List.of(futureId, paidId));
    given(bookings.lockById(futureId)).willReturn(Optional.of(futureBooking));
    given(bookings.lockById(paidId)).willReturn(Optional.of(paidBooking));
    given(payments.hasPaymentRisk(paidId, NOW)).willReturn(true);

    int expired = service.expireDue(10);

    assertThat(expired).isZero();
    then(inventory).should(never()).release(any(Booking.class), anyBoolean());
    then(bookings).should(never()).cancelPending(any(), any(), any(), any());
  }
}
