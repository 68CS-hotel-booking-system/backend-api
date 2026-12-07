package com.team.hotelbooking.booking.application.usecase.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;

import com.team.hotelbooking.booking.BookingCancellationPaymentGateway;
import com.team.hotelbooking.booking.BookingCancellationPaymentGateway.CapturedPayment;
import com.team.hotelbooking.booking.application.command.CancelHotelBookingCommand;
import com.team.hotelbooking.booking.application.port.BookingHotelPort;
import com.team.hotelbooking.booking.application.port.BookingIdentityPort;
import com.team.hotelbooking.booking.application.port.BookingInventoryPort;
import com.team.hotelbooking.booking.domain.exception.BookingErrorCode;
import com.team.hotelbooking.booking.domain.exception.BookingException;
import com.team.hotelbooking.booking.domain.model.Booking;
import com.team.hotelbooking.booking.domain.repository.BookingRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CancelHotelBookingServiceTests {
  private static final UUID ACTOR = UUID.randomUUID();
  private static final UUID HOTEL = UUID.randomUUID();
  private static final UUID ID = UUID.randomUUID();
  private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");
  @Mock BookingRepository bookings;
  @Mock BookingInventoryPort inventory;
  @Mock BookingCancellationPaymentGateway payments;
  @Mock BookingIdentityPort accounts;
  @Mock BookingHotelPort hotels;
  private CancelHotelBookingService service;

  @BeforeEach
  void setUp() {
    service =
        new CancelHotelBookingService(
            bookings, inventory, payments, Clock.fixed(NOW, ZoneOffset.UTC), accounts, hotels);
  }

  private void authorizeOwner() {
    given(accounts.findById(ACTOR))
        .willReturn(
            Optional.of(
                new BookingIdentityPort.AccountSnapshot(
                    ACTOR, "Owner", "owner@test.vn", true, true, Set.of("HOTEL_OWNER"))));
    given(hotels.findById(HOTEL))
        .willReturn(Optional.of(new BookingHotelPort.HotelSnapshot(HOTEL, ACTOR, "Hotel", true)));
  }

  @Test
  void shouldRejectActorWithoutManagementAccess() {
    given(accounts.findById(ACTOR)).willReturn(Optional.empty());
    assertThatThrownBy(
            () -> service.execute(new CancelHotelBookingCommand(ACTOR, HOTEL, ID, "Lý do")))
        .isInstanceOfSatisfying(
            BookingException.class,
            e -> assertThat(e.code()).isEqualTo(BookingErrorCode.ACCESS_DENIED));
    then(bookings).shouldHaveNoInteractions();
    then(payments).shouldHaveNoInteractions();
  }

  @Test
  void shouldRejectBookingFromAnotherHotel() {
    authorizeOwner();
    var booking = mock(Booking.class);
    given(bookings.lockById(ID)).willReturn(Optional.of(booking));
    given(booking.hotelId()).willReturn(UUID.randomUUID());
    assertThatThrownBy(
            () -> service.execute(new CancelHotelBookingCommand(ACTOR, HOTEL, ID, "Lý do")))
        .isInstanceOfSatisfying(
            BookingException.class,
            e -> assertThat(e.code()).isEqualTo(BookingErrorCode.BOOKING_NOT_FOUND));
    then(payments).shouldHaveNoInteractions();
  }

  @Test
  void shouldRejectUnverifiedPayment() {
    authorizeOwner();
    var booking = confirmedBooking();
    given(payments.findCapturedPayment(ID)).willReturn(Optional.empty());
    assertThatThrownBy(
            () -> service.execute(new CancelHotelBookingCommand(ACTOR, HOTEL, ID, "Lý do")))
        .isInstanceOfSatisfying(
            BookingException.class,
            e -> assertThat(e.code()).isEqualTo(BookingErrorCode.CANCELLATION_PAYMENT_UNVERIFIED));
    then(inventory).shouldHaveNoInteractions();
  }

  private Booking confirmedBooking() {
    var booking = mock(Booking.class);
    given(bookings.lockById(ID)).willReturn(Optional.of(booking));
    given(booking.hotelId()).willReturn(HOTEL);
    given(booking.id()).willReturn(ID);
    given(booking.status()).willReturn(Booking.Status.CONFIRMED);
    return booking;
  }

  @Test
  void shouldRecordFullRefundAndReleaseRoomsForHotelCancellation() {
    authorizeOwner();
    var booking = confirmedBooking();
    given(booking.totalAmount()).willReturn(500_000L);
    given(booking.currency()).willReturn("VND");
    given(booking.checkIn()).willReturn(LocalDate.of(2026, 12, 7));
    given(booking.standardCheckInTime()).willReturn(LocalTime.of(14, 0));
    given(payments.findCapturedPayment(ID))
        .willReturn(Optional.of(new CapturedPayment(500_000, "VND", BigDecimal.TEN)));
    var cancelled = mock(Booking.class);
    given(cancelled.status()).willReturn(Booking.Status.CANCELLED);
    given(cancelled.currency()).willReturn("VND");
    given(bookings.findById(ID)).willReturn(Optional.of(cancelled));

    var result = service.execute(new CancelHotelBookingCommand(ACTOR, HOTEL, ID, " Lý do "));

    assertThat(result.status()).isEqualTo("CANCELLED");
    assertThat(result.refundAmount()).isEqualTo(500_000);
    assertThat(result.cancellationFeeAmount()).isZero();
    assertThat(result.refundStatus()).isEqualTo("PENDING");
    then(bookings).should().cancelConfirmed(ID, ACTOR, "Lý do", true, NOW);
    then(payments)
        .should()
        .recordSettlement(
            ID,
            new BookingCancellationPaymentGateway.CancellationSettlement(
                0, 500_000, 0, BookingCancellationPaymentGateway.RefundStatus.PENDING),
            NOW);
    then(inventory).should().releaseConfirmed(ID, ACTOR, NOW);
  }
}
