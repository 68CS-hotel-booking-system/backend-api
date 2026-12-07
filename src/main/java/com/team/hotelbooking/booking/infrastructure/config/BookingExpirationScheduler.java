package com.team.hotelbooking.booking.infrastructure.config;

import com.team.hotelbooking.booking.application.usecase.impl.ExpirePendingBookingsService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@Profile("!test")
@ConditionalOnProperty(
    name = "booking.expiration-scheduler.enabled",
    havingValue = "true",
    matchIfMissing = true)
public class BookingExpirationScheduler {
  private static final int BATCH_SIZE = 100;

  private final ExpirePendingBookingsService expirePendingBookings;

  public BookingExpirationScheduler(ExpirePendingBookingsService expirePendingBookings) {
    this.expirePendingBookings = expirePendingBookings;
  }

  @Scheduled(fixedDelayString = "${booking.expiration-scheduler.fixed-delay-ms:60000}")
  public void expireOverdueHolds() {
    expirePendingBookings.expireDue(BATCH_SIZE);
  }
}
