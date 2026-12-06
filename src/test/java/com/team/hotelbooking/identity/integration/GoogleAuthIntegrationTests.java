package com.team.hotelbooking.identity.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.team.hotelbooking.identity.api.AuthCookieManager;
import com.team.hotelbooking.identity.application.usecase.impl.GoogleAccountService.VerifiedAccount;
import com.team.hotelbooking.identity.infrastructure.integration.GoogleIdTokens;
import com.team.hotelbooking.support.config.TestcontainersConfiguration;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@Tag("UC-005")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@DisplayName("Đăng nhập Google qua HTTP và PostgreSQL, giả lập xác minh Google")
class GoogleAuthIntegrationTests {
  private static final String PATH = "/api/v1/auth/google";
  private static final String EMAIL = "google-auth-it@gmail.com";
  private static final String SUBJECT = "google-auth-it";
  private static final UUID USER_ID = UUID.fromString("1d100000-0000-4000-8000-000000000001");
  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private ObjectMapper mapper;
  @MockitoBean private GoogleIdTokens google;

  @BeforeEach
  void configureGoogleClient() {
    given(google.clientId()).willReturn("test.apps.googleusercontent.com");
  }

  @AfterEach
  void removeOwnedAccount() {
    jdbc.update(
        "DELETE FROM refresh_tokens WHERE user_id IN (SELECT id FROM users WHERE email = ?)",
        EMAIL);
    jdbc.update(
        "DELETE FROM google_identities WHERE user_id IN (SELECT id FROM users WHERE email = ?)",
        EMAIL);
    jdbc.update(
        "DELETE FROM user_roles WHERE user_id IN (SELECT id FROM users WHERE email = ?)", EMAIL);
    jdbc.update("DELETE FROM users WHERE email = ?", EMAIL);
  }

  @Test
  @DisplayName("Khách mới thiếu điện thoại không được tạo tài khoản hoặc phiên")
  void shouldRequirePhoneWhenGoogleAccountIsNotEnrolled() throws Exception {
    // Given
    Cookie nonce = challenge("new-subject");

    // When
    ResultActions response = signIn(nonce, null);

    // Then
    response
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("GOOGLE_PHONE_REQUIRED"))
        .andExpect(header().doesNotExist("Set-Cookie"));
    assertThat(accountCount()).isZero();
  }

  @Test
  @DisplayName("Khách mới đủ thông tin được lưu, liên kết Google và cấp cookie phiên")
  void shouldCreateVerifiedAccountWhenEnrollmentIsComplete() throws Exception {
    // Given
    Cookie nonce = challenge(SUBJECT);

    // When
    ResultActions response = signIn(nonce, "0981116543");

    // Then
    response
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.user.email").value(EMAIL))
        .andExpect(jsonPath("$.data.user.emailVerified").value(true))
        .andExpect(jsonPath("$.data.refreshToken").isEmpty())
        .andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(
            header()
                .stringValues(
                    "Set-Cookie",
                    hasItems(
                        containsString("Max-Age=0"),
                        containsString("refresh_token="),
                        containsString("XSRF-TOKEN="))));
    assertThat(accountCount()).isEqualTo(1);
    var account =
        jdbc.queryForMap(
            "SELECT u.phone, u.status, u.email_verified_at FROM users u JOIN google_identities g ON g.user_id = u.id WHERE g.subject = ?",
            SUBJECT);
    assertThat(account).containsEntry("phone", "+84981116543").containsEntry("status", "active");
    assertThat(account.get("email_verified_at")).isNotNull();
  }

  @Test
  @DisplayName("Khách Google quay lại dùng đúng tài khoản cũ và không cần nhập lại điện thoại")
  void shouldReuseAccountWhenGoogleSubjectIsAlreadyLinked() throws Exception {
    // Given
    seedLinkedAccount();
    Cookie nonce = challenge(SUBJECT);

    // When
    ResultActions response = signIn(nonce, null);

    // Then
    response
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.user.id").value(USER_ID.toString()));
    assertThat(accountCount()).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM google_identities WHERE user_id = ?", Integer.class, USER_ID))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("Subject Google khác không được chiếm tài khoản đã có cùng email")
  void shouldRejectEnrollmentWhenAnotherSubjectUsesExistingEmail() throws Exception {
    // Given
    seedLinkedAccount();
    Cookie nonce = challenge("unlinked-subject");

    // When
    ResultActions response = signIn(nonce, "0981116543");

    // Then
    response
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_USED"))
        .andExpect(header().doesNotExist("Set-Cookie"));
    assertThat(accountCount()).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM google_identities WHERE subject = ?",
                Integer.class,
                "unlinked-subject"))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Integer.class, USER_ID))
        .isZero();
  }

  private void seedLinkedAccount() {
    jdbc.update(
        """
        INSERT INTO users (id, email, password_hash, full_name, phone, status, email_verified_at)
        VALUES (?, ?, 'unused-google-password', 'Khách Google', '+84981116543', 'active',
                TIMESTAMPTZ '2026-12-01T00:00:00Z')
        """,
        USER_ID,
        EMAIL);
    jdbc.update(
        "INSERT INTO user_roles (user_id, role_id) SELECT ?, id FROM roles WHERE role_key = 'CUSTOMER'",
        USER_ID);
    jdbc.update("INSERT INTO google_identities (subject, user_id) VALUES (?, ?)", SUBJECT, USER_ID);
  }

  private int accountCount() {
    return jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Integer.class, EMAIL);
  }

  private ResultActions signIn(Cookie nonce, String phone) throws Exception {
    String body =
        phone == null
            ? "{\"credential\":\"credential\"}"
            : "{\"credential\":\"credential\",\"phone\":\"" + phone + "\"}";
    return mvc.perform(
        post(PATH).cookie(nonce).contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private Cookie challenge(String subject) throws Exception {
    var response =
        mvc.perform(get(PATH))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.clientId").value("test.apps.googleusercontent.com"))
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(header().string("Set-Cookie", containsString("SameSite=Strict")))
            .andReturn()
            .getResponse();
    String nonce =
        mapper.readTree(response.getContentAsString()).path("data").path("nonce").asText();
    assertThat(nonce).isNotBlank();
    given(google.verify("credential", nonce))
        .willReturn(new VerifiedAccount(subject, EMAIL, "Khách Google", true));
    return new Cookie(AuthCookieManager.GOOGLE_NONCE_COOKIE_NAME, nonce);
  }
}
