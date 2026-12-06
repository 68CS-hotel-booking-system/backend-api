package com.team.hotelbooking.identity.api.dto.response;

import static org.assertj.core.api.Assertions.assertThat;

import com.team.hotelbooking.identity.application.result.LoginResult;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayName("Không để token phiên lộ qua toString dùng trong chẩn đoán")
class SessionResponseTests {
  @ParameterizedTest(name = "{0}")
  @MethodSource("sensitiveValues")
  @DisplayName("Result và response chứa token đều che bí mật khi chuyển thành chuỗi")
  void shouldRedactTokensWhenSessionIsConvertedToString(String scenario, Object value) {
    // When
    String rendered = value.toString();

    // Then
    assertThat(rendered)
        .contains("REDACTED")
        .doesNotContain("sensitive-access-token", "sensitive-refresh-token");
  }

  private static Stream<Arguments> sensitiveValues() {
    var result =
        new LoginResult(
            "sensitive-access-token",
            "sensitive-refresh-token",
            "Bearer",
            Instant.parse("2026-12-06T12:00:00Z"),
            new LoginResult.UserInfo(
                UUID.fromString("1d000000-0000-4000-8000-000000000006"),
                "guest@example.com",
                "Khách thử",
                "+84912345678",
                "active",
                true,
                0L),
            false,
            Instant.parse("2026-12-13T12:00:00Z"));
    return Stream.of(
        Arguments.of("Kết quả ứng dụng", result),
        Arguments.of("Response HTTP", LoginResponse.from(result, true)));
  }
}
