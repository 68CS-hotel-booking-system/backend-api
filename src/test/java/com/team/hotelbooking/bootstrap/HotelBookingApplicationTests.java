package com.team.hotelbooking.bootstrap;

import com.team.hotelbooking.support.config.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class HotelBookingApplicationTests {

  @Test
  void contextLoads() {}
}
