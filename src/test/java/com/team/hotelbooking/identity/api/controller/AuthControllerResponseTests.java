package com.team.hotelbooking.identity.api.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.team.hotelbooking.identity.api.AuthCookieManager;
import com.team.hotelbooking.identity.api.exception.IdentityExceptionHandler;
import com.team.hotelbooking.identity.application.command.LoginCommand;
import com.team.hotelbooking.identity.application.command.RegisterCommand;
import com.team.hotelbooking.identity.application.command.ResetPasswordCommand;
import com.team.hotelbooking.identity.application.result.ForgotPasswordResult;
import com.team.hotelbooking.identity.application.result.LoginResult;
import com.team.hotelbooking.identity.application.result.RegisterResult;
import com.team.hotelbooking.identity.application.result.ResetPasswordResult;
import com.team.hotelbooking.identity.application.result.VerifyEmailResult;
import com.team.hotelbooking.identity.application.usecase.ForgotPasswordUseCase;
import com.team.hotelbooking.identity.application.usecase.LoginUseCase;
import com.team.hotelbooking.identity.application.usecase.LogoutUseCase;
import com.team.hotelbooking.identity.application.usecase.RefreshTokenUseCase;
import com.team.hotelbooking.identity.application.usecase.RegisterUseCase;
import com.team.hotelbooking.identity.application.usecase.ResetPasswordUseCase;
import com.team.hotelbooking.identity.application.usecase.VerifyEmailUseCase;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.shared.config.JacksonConfig;
import com.team.hotelbooking.shared.web.GlobalExceptionHandler;
import com.team.hotelbooking.shared.web.ProblemDetailFactory;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
@DisplayName("Hợp đồng HTTP xác thực: JSON, cookie và lỗi")
class AuthControllerResponseTests {
  private static final String BASE = "/api/v1/auth";
  private static final UUID USER_ID = UUID.fromString("23c53d62-03e2-48f3-bd5e-33d51d31e3fd");
  private static final String EMAIL = "user@example.com";
  private static final String PASSWORD = "valid-password";
  private static final Instant NOW = Instant.parse("2026-12-06T07:30:00.123456789Z");
  private static final String REFRESH_TOKEN = "new-refresh-token";
  private static final String BODY_TOKEN_JSON = "{\"refreshToken\":\"body-token\"}";
  @Mock private RegisterUseCase register;
  @Mock private VerifyEmailUseCase verifyEmail;
  @Mock private LoginUseCase login;
  @Mock private RefreshTokenUseCase refresh;
  @Mock private LogoutUseCase logout;
  @Mock private ForgotPasswordUseCase forgotPassword;
  @Mock private ResetPasswordUseCase resetPassword;
  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    var controller =
        new AuthController(
            register,
            verifyEmail,
            login,
            refresh,
            logout,
            forgotPassword,
            resetPassword,
            new AuthCookieManager(Clock.fixed(NOW, ZoneOffset.UTC), false));
    JsonMapper.Builder mapper = JsonMapper.builder();
    new JacksonConfig().jsonCustomizer().customize(mapper);
    mvc =
        MockMvcBuilders.standaloneSetup(controller)
            .setMessageConverters(new JacksonJsonHttpMessageConverter(mapper))
            .setControllerAdvice(
                new IdentityExceptionHandler(new ProblemDetailFactory()),
                new GlobalExceptionHandler(new ProblemDetailFactory()))
            .build();
  }

  @Nested
  @DisplayName("POST /api/v1/auth/register")
  @Tag("UC-003")
  class RegisterApiTests {
    private static final String REQUEST =
        """
        {"email":"user@example.com","password":"valid-password",
         "fullName":"Nguyễn Văn A","phone":"+84912345678"}
        """;
    private final RegisterCommand command =
        new RegisterCommand(EMAIL, PASSWORD, "Nguyễn Văn A", "+84912345678");

    @Test
    @DisplayName("Đăng ký trả tài khoản chờ xác minh, không trả hash mật khẩu")
    void shouldReturnPendingAccountWhenRegistrationSucceeds() throws Exception {
      // Given
      given(register.execute(command))
          .willReturn(
              new RegisterResult(
                  USER_ID, EMAIL, "Nguyễn Văn A", "+84912345678", "pending", false, 0L));

      // When
      ResultActions response = perform("/register", REQUEST);

      // Then
      response
          .andExpect(status().isCreated())
          .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
          .andExpect(jsonPath("$.message").value("Đăng ký thành công."))
          .andExpect(jsonPath("$.data.id").value(USER_ID.toString()))
          .andExpect(jsonPath("$.data.email").value(EMAIL))
          .andExpect(jsonPath("$.data.fullName").value("Nguyễn Văn A"))
          .andExpect(jsonPath("$.data.phone").value("+84912345678"))
          .andExpect(jsonPath("$.data.status").value("pending"))
          .andExpect(jsonPath("$.data.emailVerified").value(false))
          .andExpect(jsonPath("$.data.version").value(0))
          .andExpect(jsonPath("$.data.passwordHash").doesNotExist())
          .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @ParameterizedTest
    @ValueSource(strings = {"EMAIL_ALREADY_USED", "PHONE_ALREADY_USED"})
    @DisplayName("Email hoặc điện thoại đã dùng trả lỗi xung đột theo đặc tả")
    void shouldReturnConflictWhenAccountIdentifierIsAlreadyUsed(String code) throws Exception {
      // Given
      given(register.execute(command))
          .willThrow(new IdentityException(IdentityErrorCode.valueOf(code)));

      // When
      ResultActions response = perform("/register", REQUEST);

      // Then
      assertProblem(response, 409, code);
    }

    @Test
    @DisplayName("Lỗi bất ngờ không để lộ thông tin kết nối nội bộ")
    void shouldHideInternalDetailsWhenRegistrationFailsUnexpectedly() throws Exception {
      // Given
      given(register.execute(command))
          .willThrow(new IllegalStateException("private-storage-detail"));

      // When
      ResultActions response = perform("/register", REQUEST);

      // Then
      assertProblem(response, 500, "INTERNAL_ERROR");
      response.andExpect(content().string(not(containsString("private-storage-detail"))));
    }
  }

  @Nested
  @DisplayName("POST /api/v1/auth/login")
  @Tag("UC-001")
  class LoginApiTests {
    @ParameterizedTest(name = "Ghi nhớ đăng nhập = {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("Đăng nhập trả access token trong JSON và refresh token trong cookie")
    void shouldReturnAccessTokenAndCookieSessionWhenLoginSucceeds(boolean rememberMe)
        throws Exception {
      // Given
      given(login.execute(new LoginCommand(EMAIL, PASSWORD, rememberMe, "127.0.0.1")))
          .willReturn(session(rememberMe));
      String body =
          """
          {"email":"user@example.com","password":"valid-password","rememberMe":%s}
          """
              .formatted(rememberMe);

      // When
      ResultActions response = perform("/login", body);

      // Then
      assertSession(response, "Đăng nhập thành công.");
      response.andExpect(
          header()
              .stringValues(
                  HttpHeaders.SET_COOKIE,
                  hasItems(containsString(rememberMe ? "Max-Age=604800" : "HttpOnly"))));
    }

    @ParameterizedTest(name = "{0} → HTTP {1}")
    @CsvSource({
      "INVALID_CREDENTIALS,401",
      "ACCOUNT_LOCKED,403",
      "EMAIL_NOT_VERIFIED,403",
      "RATE_LIMIT_EXCEEDED,429"
    })
    @DisplayName("Đăng nhập bị từ chối trả đúng mã lỗi và không cấp cookie")
    void shouldRejectLoginWhenCredentialsOrAccountAreUnavailable(String code, int status)
        throws Exception {
      // Given
      given(login.execute(new LoginCommand(EMAIL, PASSWORD, false, "127.0.0.1")))
          .willThrow(new IdentityException(IdentityErrorCode.valueOf(code)));

      // When
      ResultActions response =
          perform("/login", "{\"email\":\"user@example.com\",\"password\":\"valid-password\"}");

      // Then
      assertProblem(response, status, code);
      response.andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }
  }

  @Nested
  @DisplayName("POST /api/v1/auth/refresh")
  @Tag("auth-session")
  class RefreshApiTests {
    @Test
    @DisplayName("Refresh ưu tiên cookie có CSRF hợp lệ thay cho token trong body")
    void shouldUseCookieTokenWhenBothCookieAndBodyAreProvided() throws Exception {
      // Given
      given(refresh.execute("cookie-token")).willReturn(session(false));

      // When
      ResultActions response =
          mvc.perform(
              cookieRequest("/refresh")
                  .content(BODY_TOKEN_JSON)
                  .header("X-XSRF-TOKEN", "csrf-token"));

      // Then
      assertSession(response, "Làm mới phiên đăng nhập thành công.");
    }

    @Test
    @DisplayName("Client không dùng cookie vẫn được refresh bằng token trong body")
    void shouldUseBodyTokenWhenRefreshCookieIsAbsent() throws Exception {
      // Given
      given(refresh.execute("body-token")).willReturn(session(false));

      // When
      ResultActions response = perform("/refresh", BODY_TOKEN_JSON);

      // Then
      assertSession(response, "Làm mới phiên đăng nhập thành công.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"INVALID_REFRESH_TOKEN", "REFRESH_TOKEN_REUSED"})
    @DisplayName("Refresh token sai hoặc dùng lại xóa cookie phiên và trả 401")
    void shouldClearCookiesWhenRefreshTokenIsRejected(String code) throws Exception {
      // Given
      given(refresh.execute("body-token"))
          .willThrow(new IdentityException(IdentityErrorCode.valueOf(code)));

      // When
      ResultActions response = perform("/refresh", BODY_TOKEN_JSON);

      // Then
      assertProblem(response, 401, code);
      assertClearedCookies(response);
    }

    @Test
    @DisplayName("Refresh không có token bị từ chối trước khi gọi use case")
    void shouldRejectRefreshWhenNoTokenIsProvided() throws Exception {
      // When
      ResultActions response = mvc.perform(post(BASE + "/refresh"));

      // Then
      assertProblem(response, 401, "INVALID_REFRESH_TOKEN");
      assertClearedCookies(response);
      verifyNoInteractions(refresh);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"/refresh", "/logout"})
  @DisplayName("Endpoint dùng refresh cookie từ chối CSRF sai trước khi đổi trạng thái phiên")
  void shouldRejectCookieAuthenticationWhenCsrfHeaderDoesNotMatch(String path) throws Exception {
    // When
    ResultActions response = mvc.perform(cookieRequest(path).header("X-XSRF-TOKEN", "wrong-csrf"));

    // Then
    assertProblem(response, 400, "VALIDATION_FAILED");
    verifyNoInteractions(refresh, logout);
  }

  @Nested
  @DisplayName("POST /api/v1/auth/logout")
  @Tag("UC-006")
  class LogoutApiTests {
    @Test
    @DisplayName("Đăng xuất luôn xóa cookie và trả data null")
    void shouldClearCookiesWhenLogoutSucceeds() throws Exception {
      // When
      ResultActions response = perform("/logout", BODY_TOKEN_JSON);

      // Then
      response
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.message").value("Đăng xuất thành công."))
          .andExpect(jsonPath("$.data").isEmpty())
          .andExpect(header().string("Cache-Control", "no-store"));
      assertClearedCookies(response);
      verify(logout).execute("body-token");
    }

    @Test
    @DisplayName("Vẫn xóa cookie khi lưu thu hồi phiên gặp lỗi")
    void shouldClearCookiesWhenLogoutStorageFails() throws Exception {
      // Given
      willThrow(new IllegalStateException("private-storage-detail"))
          .given(logout)
          .execute("body-token");

      // When
      ResultActions response = perform("/logout", BODY_TOKEN_JSON);

      // Then
      assertProblem(response, 500, "INTERNAL_ERROR");
      assertClearedCookies(response);
      response.andExpect(content().string(not(containsString("private-storage-detail"))));
    }
  }

  @Nested
  @DisplayName("Xác minh email và khôi phục mật khẩu")
  class AccountRecoveryApiTests {
    @Test
    @DisplayName("Xác minh email thành công cấp phiên bằng cookie")
    @Tag("UC-004")
    void shouldIssueSessionWhenEmailVerificationSucceeds() throws Exception {
      // Given
      given(verifyEmail.execute("verification-token"))
          .willReturn(new VerifyEmailResult(true, session(false)));

      // When
      ResultActions response =
          perform("/email-verifications", "{\"token\":\"verification-token\"}");

      // Then
      assertSession(response, "Xác minh email bằng token thành công.");
      response.andExpect(jsonPath("$.data.accepted").value(true));
    }

    @Test
    @DisplayName("Quên mật khẩu trả thông báo chung và không cache")
    @Tag("UC-002")
    void shouldReturnNeutralMessageWhenPasswordResetIsRequested() throws Exception {
      // Given
      given(forgotPassword.execute(EMAIL)).willReturn(new ForgotPasswordResult(true));

      // When
      ResultActions response = perform("/forgot-password", "{\"email\":\"user@example.com\"}");

      // Then
      response
          .andExpect(status().isOk())
          .andExpect(header().string("Cache-Control", "no-store"))
          .andExpect(jsonPath("$.data.accepted").value(true))
          .andExpect(
              jsonPath("$.message")
                  .value("Nếu tài khoản đủ điều kiện, hệ thống sẽ gửi email đặt lại mật khẩu."));
    }

    @Test
    @DisplayName("Đặt lại mật khẩu ánh xạ đúng token và mật khẩu mới vào use case")
    @Tag("UC-002")
    void shouldReturnResetConfirmationWhenPasswordResetSucceeds() throws Exception {
      // Given
      given(resetPassword.execute(new ResetPasswordCommand("reset-token", "new-password")))
          .willReturn(new ResetPasswordResult(true));

      // When
      ResultActions response =
          perform(
              "/reset-password", "{\"token\":\"reset-token\",\"newPassword\":\"new-password\"}");

      // Then
      response
          .andExpect(status().isOk())
          .andExpect(header().string("Cache-Control", "no-store"))
          .andExpect(jsonPath("$.data.reset").value(true))
          .andExpect(
              jsonPath("$.message").value("Đặt lại mật khẩu thành công. Vui lòng đăng nhập lại."));
    }
  }

  private LoginResult session(boolean rememberMe) {
    return new LoginResult(
        "access-token",
        REFRESH_TOKEN,
        "Bearer",
        NOW.plusSeconds(900),
        new LoginResult.UserInfo(
            USER_ID, EMAIL, "Nguyễn Văn A", "+84912345678", "active", true, 1L),
        rememberMe,
        NOW.plusSeconds(604800));
  }

  private ResultActions perform(String path, String body) throws Exception {
    return mvc.perform(post(BASE + path).contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private MockHttpServletRequestBuilder cookieRequest(String path) {
    return post(BASE + path)
        .contentType(MediaType.APPLICATION_JSON)
        .cookie(
            new Cookie("refresh_token", "cookie-token"), new Cookie("XSRF-TOKEN", "csrf-token"));
  }

  private void assertSession(ResultActions response, String message) throws Exception {
    response
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(header().string("Pragma", "no-cache"))
        .andExpect(jsonPath("$.message").value(message))
        .andExpect(jsonPath("$.data.accessToken").value("access-token"))
        .andExpect(jsonPath("$.data.expiresAt").value(NOW.plusSeconds(900).toString()))
        .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
        .andExpect(jsonPath("$.data.user.id").value(USER_ID.toString()))
        .andExpect(jsonPath("$.data.user.email").value(EMAIL))
        .andExpect(jsonPath("$.data.user.fullName").value("Nguyễn Văn A"))
        .andExpect(jsonPath("$.data.user.phone").value("+84912345678"))
        .andExpect(jsonPath("$.data.user.status").value("active"))
        .andExpect(jsonPath("$.data.user.emailVerified").value(true))
        .andExpect(jsonPath("$.data.user.version").value(1))
        .andExpect(jsonPath("$.data.user.passwordHash").doesNotExist())
        .andExpect(content().string(not(containsString(REFRESH_TOKEN))))
        .andExpect(
            header()
                .stringValues(
                    HttpHeaders.SET_COOKIE,
                    hasItems(
                        containsString("refresh_token=" + REFRESH_TOKEN),
                        containsString("XSRF-TOKEN="))));
  }

  private void assertClearedCookies(ResultActions response) throws Exception {
    response.andExpect(
        header()
            .stringValues(
                HttpHeaders.SET_COOKIE,
                hasItems(containsString("refresh_token=;"), containsString("XSRF-TOKEN=;"))));
    var cookies = response.andReturn().getResponse().getHeaders(HttpHeaders.SET_COOKIE);
    assertThat(cookies).hasSize(2).allSatisfy(value -> assertThat(value).contains("Max-Age=0"));
  }

  private void assertProblem(ResultActions response, int httpStatus, String code) throws Exception {
    response
        .andExpect(status().is(httpStatus))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(httpStatus))
        .andExpect(jsonPath("$.code").value(code))
        .andExpect(jsonPath("$.traceId").isNotEmpty())
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.message").doesNotExist());
  }
}
