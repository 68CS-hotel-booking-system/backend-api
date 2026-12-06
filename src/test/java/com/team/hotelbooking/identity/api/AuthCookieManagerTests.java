package com.team.hotelbooking.identity.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

@DisplayName("Cookie phiên đăng nhập và bảo vệ CSRF")
class AuthCookieManagerTests {
  private static final Instant NOW = Instant.parse("2026-12-06T07:30:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
  private final AuthCookieManager manager = new AuthCookieManager(CLOCK, false);

  @Nested
  @DisplayName("Tạo và xóa cookie")
  class SessionCookies {
    @Test
    @DisplayName("Ghi nhớ đăng nhập đặt hạn cho cả refresh và CSRF cookie")
    void shouldPersistCookiesUntilRefreshExpiryWhenRememberMeIsEnabled() {
      // Given
      var response = new MockHttpServletResponse();
      Instant expiresAt = NOW.plus(Duration.ofDays(7));

      // When
      manager.addAuthCookies(
          response, new MockHttpServletRequest(), "raw-refresh", true, expiresAt);

      // Then
      assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).hasSize(2);
      assertThat(cookie(response, "refresh_token"))
          .contains(
              "refresh_token=raw-refresh",
              "Path=/api/v1/auth",
              "HttpOnly",
              "SameSite=Lax",
              "Max-Age=604800");
      assertThat(cookie(response, "XSRF-TOKEN"))
          .contains("Path=/", "SameSite=Lax", "Max-Age=604800")
          .doesNotContain("HttpOnly");
    }

    @Test
    @DisplayName("Không ghi nhớ đăng nhập tạo cookie chỉ tồn tại trong phiên trình duyệt")
    void shouldCreateSessionCookiesWhenRememberMeIsDisabled() {
      // Given
      var response = new MockHttpServletResponse();

      // When
      manager.addAuthCookies(
          response, new MockHttpServletRequest(), "raw-refresh", false, NOW.plusSeconds(3600));

      // Then
      assertThat(response.getHeaders(HttpHeaders.SET_COOKIE))
          .hasSize(2)
          .allSatisfy(value -> assertThat(value).doesNotContain("Max-Age", "Expires"));
      assertThat(cookie(response, "refresh_token")).contains("HttpOnly");
      assertThat(cookie(response, "XSRF-TOKEN")).doesNotContain("HttpOnly");
    }

    @Test
    @DisplayName("Đăng xuất xóa cả hai cookie tại đúng đường dẫn đã tạo")
    void shouldExpireBothCookiesWhenSessionIsCleared() {
      // Given
      var response = new MockHttpServletResponse();

      // When
      manager.clearAuthCookies(response, new MockHttpServletRequest());

      // Then
      assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).hasSize(2);
      assertThat(cookie(response, "refresh_token")).contains("Path=/api/v1/auth", "Max-Age=0");
      assertThat(cookie(response, "XSRF-TOKEN")).contains("Path=/", "Max-Age=0");
    }

    @ParameterizedTest(name = "HTTPS={0}, proxy HTTPS={1}, cấu hình Secure={2}")
    @CsvSource({"true,false,false", "false,true,false", "false,false,true"})
    @DisplayName("Cả hai cookie có Secure khi kết nối hoặc cấu hình yêu cầu HTTPS")
    void shouldSecureBothCookiesWhenHttpsIsRequired(
        boolean https, boolean forwardedHttps, boolean configuredSecure) {
      // Given
      var request = new MockHttpServletRequest();
      request.setSecure(https);
      if (forwardedHttps) {
        request.addHeader("X-Forwarded-Proto", "https");
      }
      var secureManager = new AuthCookieManager(CLOCK, configuredSecure);
      var response = new MockHttpServletResponse();

      // When
      secureManager.addAuthCookies(response, request, "raw-refresh", false, null);

      // Then
      assertThat(response.getHeaders(HttpHeaders.SET_COOKIE))
          .hasSize(2)
          .allSatisfy(value -> assertThat(value).contains("Secure"));
    }
  }

  @Nested
  @DisplayName("Đọc token và kiểm CSRF")
  class CookieAuthentication {
    @Test
    @DisplayName("Đọc refresh token từ đúng cookie, bỏ qua cookie khác")
    void shouldExtractRefreshTokenWhenAuthCookieExists() {
      // Given
      var request = new MockHttpServletRequest();
      request.setCookies(new Cookie("other", "value"), new Cookie("refresh_token", "cookie-token"));

      // When
      var token = manager.extractRefreshToken(request);

      // Then
      assertThat(token).contains("cookie-token");
    }

    @Test
    @DisplayName("Chấp nhận double-submit CSRF khi header khớp cookie")
    void shouldAcceptCsrfWhenHeaderMatchesCookie() {
      // Given
      var request = new MockHttpServletRequest();
      request.setCookies(new Cookie("XSRF-TOKEN", "csrf-secret"));
      request.addHeader("X-XSRF-TOKEN", "csrf-secret");

      // When / Then
      assertThatCode(() -> manager.validateCsrf(request)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Chấp nhận dấu hiệu XMLHttpRequest theo hợp đồng CSRF hiện tại")
    void shouldAcceptCsrfWhenRequestedWithHeaderIdentifiesAjax() {
      // Given
      var request = new MockHttpServletRequest();
      request.addHeader("X-Requested-With", "XMLHttpRequest");

      // When / Then
      assertThatCode(() -> manager.validateCsrf(request)).doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "Cookie={0}, header={1}")
    @CsvSource(
        value = {"csrf|wrong", "csrf|NULL", "NULL|csrf", "NULL|NULL"},
        delimiter = '|',
        nullValues = "NULL")
    @DisplayName("Từ chối CSRF khi thiếu một phía hoặc giá trị không khớp")
    void shouldRejectCsrfWhenCookieAndHeaderDoNotMatch(String cookie, String header) {
      // Given
      var request = new MockHttpServletRequest();
      if (cookie != null) {
        request.setCookies(new Cookie("XSRF-TOKEN", cookie));
      }
      if (header != null) {
        request.addHeader("X-XSRF-TOKEN", header);
      }

      // When / Then
      assertThatThrownBy(() -> manager.validateCsrf(request))
          .isInstanceOfSatisfying(
              IdentityException.class,
              error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.VALIDATION_FAILED));
    }
  }

  private static String cookie(MockHttpServletResponse response, String name) {
    return response.getHeaders(HttpHeaders.SET_COOKIE).stream()
        .filter(value -> value.startsWith(name + "="))
        .findFirst()
        .orElseThrow();
  }
}
