package com.team.hotelbooking.support;

import com.team.hotelbooking.HotelBookingBackendApplication;
import com.team.hotelbooking.support.config.TestcontainersConfiguration;
import org.springframework.boot.SpringApplication;

public class TestHotelBookingApplication {

  public static void main(String[] args) {
    SpringApplication.from(HotelBookingBackendApplication::main)
        .with(TestcontainersConfiguration.class)
        .withAdditionalProfiles("test")
        .run(args);
  }
}
