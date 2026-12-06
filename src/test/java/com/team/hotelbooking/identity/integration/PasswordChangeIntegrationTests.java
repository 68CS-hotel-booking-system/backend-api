package com.team.hotelbooking.identity.integration;

import static com.team.hotelbooking.identity.integration.IdentityAccountFixture.NOW;
import static com.team.hotelbooking.identity.integration.IdentityAccountFixture.PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.team.hotelbooking.identity.application.command.ChangePasswordCommand;
import com.team.hotelbooking.identity.application.command.LoginCommand;
import com.team.hotelbooking.identity.application.port.OpaqueTokens;
import com.team.hotelbooking.identity.application.port.PasswordHasher;
import com.team.hotelbooking.identity.application.usecase.ChangePasswordUseCase;
import com.team.hotelbooking.identity.application.usecase.LoginUseCase;
import com.team.hotelbooking.identity.domain.model.PasswordResetToken;
import com.team.hotelbooking.identity.domain.repository.PasswordResetTokenRepository;
import com.team.hotelbooking.support.config.TestcontainersConfiguration;
import java.time.Clock;
import java.time.ZoneOffset;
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
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Tag("identity-password")
@DisplayName("Đổi mật khẩu qua HTTP, JWT thật và transaction PostgreSQL")
class PasswordChangeIntegrationTests {
  private static final UUID USER_ID = UUID.fromString("1d300000-0000-4000-8000-000000000001");
  private static final UUID OTHER_ID = UUID.fromString("1d300000-0000-4000-8000-000000000002");
  private static final UUID RESET_ID = UUID.fromString("1d300000-0000-4000-8000-000000000003");
  private static final String NEW_PASSWORD = "new-password";
  @Autowired private LoginUseCase login;
  @Autowired private ChangePasswordUseCase changePassword;
  @Autowired private PasswordResetTokenRepository resetTokens;
  @Autowired private PasswordHasher passwords;
  @Autowired private OpaqueTokens tokens;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private MockMvc mvc;
  @MockitoBean private Clock clock;
  private IdentityAccountFixture fixture;

  @BeforeEach
  void seedAccounts() {
    given(clock.instant()).willReturn(NOW);
    given(clock.getZone()).willReturn(ZoneOffset.UTC);
    fixture = new IdentityAccountFixture(jdbc, passwords);
    fixture.verifiedUser(USER_ID, "+84983333001", "CUSTOMER");
    fixture.verifiedUser(OTHER_ID, "+84983333002", "CUSTOMER");
    resetTokens.add(
        new PasswordResetToken(
            RESET_ID,
            USER_ID,
            tokens.hash("priority-reset-token"),
            NOW.plusSeconds(1800),
            NOW,
            null,
            false));
  }

  @AfterEach
  void removeFaultInjectionAndAccounts() {
    jdbc.execute("DROP TRIGGER IF EXISTS identity_change_password_fault ON refresh_tokens");
    jdbc.execute("DROP FUNCTION IF EXISTS identity_change_password_fault()");
    fixture.removeUsers(USER_ID, OTHER_ID);
  }

  @Test
  @DisplayName("Đổi mật khẩu thu hồi token cũ; JWT mới đăng nhập được và tài khoản khác giữ phiên")
  void shouldInvalidateOldCredentialsWhenPasswordChangeCommits() throws Exception {
    // Given
    var oldSession =
        login.execute(new LoginCommand(IdentityAccountFixture.email(USER_ID), PASSWORD));
    login.execute(new LoginCommand(IdentityAccountFixture.email(USER_ID), PASSWORD, true));
    var otherSession =
        login.execute(new LoginCommand(IdentityAccountFixture.email(OTHER_ID), PASSWORD));
    getProfile(oldSession.accessToken()).andExpect(status().isOk());

    // When
    ResultActions response =
        mvc.perform(
            post("/api/v1/users/me/password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + oldSession.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
            {"currentPassword":"old-password","newPassword":"new-password"}
            """));

    // Then
    response
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.data.changed").value(true));
    String storedHash =
        jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, USER_ID);
    assertThat(passwords.matches(NEW_PASSWORD, storedHash)).isTrue();
    assertThat(passwords.matches(PASSWORD, storedHash)).isFalse();
    assertThat(
            jdbc.queryForObject("SELECT auth_version FROM users WHERE id = ?", Long.class, USER_ID))
        .isEqualTo(4L);
    assertThat(
            jdbc.queryForObject(
                "SELECT revoked FROM password_reset_tokens WHERE id = ?", Boolean.class, RESET_ID))
        .isTrue();
    assertThat(
            jdbc.queryForList(
                "SELECT revoked FROM refresh_tokens WHERE user_id = ?", Boolean.class, USER_ID))
        .hasSize(2)
        .containsOnly(true);
    getProfile(oldSession.accessToken()).andExpect(status().isUnauthorized());
    getProfile(otherSession.accessToken()).andExpect(status().isOk());
    assertThat(
            jdbc.queryForList(
                "SELECT revoked FROM refresh_tokens WHERE user_id = ?", Boolean.class, OTHER_ID))
        .containsExactly(false);
    var newSession =
        login.execute(new LoginCommand(IdentityAccountFixture.email(USER_ID), NEW_PASSWORD));
    getProfile(newSession.accessToken()).andExpect(status().isOk());
  }

  @Test
  @DisplayName("Sai mật khẩu hiện tại trả 400 và giữ nguyên tài khoản cùng mọi token")
  void shouldPreserveAccountWhenCurrentPasswordIsIncorrect() throws Exception {
    // Given
    var session = login.execute(new LoginCommand(IdentityAccountFixture.email(USER_ID), PASSWORD));
    var before = jdbc.queryForMap("SELECT * FROM users WHERE id = ?", USER_ID);

    // When
    ResultActions response =
        mvc.perform(
            post("/api/v1/users/me/password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + session.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
            {"currentPassword":"wrong-password","newPassword":"new-password"}
            """));

    // Then
    response
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_INCORRECT"));
    assertThat(jdbc.queryForMap("SELECT * FROM users WHERE id = ?", USER_ID)).isEqualTo(before);
    assertThat(
            jdbc.queryForObject(
                "SELECT revoked FROM password_reset_tokens WHERE id = ?", Boolean.class, RESET_ID))
        .isFalse();
    assertThat(
            jdbc.queryForList(
                "SELECT revoked FROM refresh_tokens WHERE user_id = ?", Boolean.class, USER_ID))
        .containsExactly(false);
    getProfile(session.accessToken()).andExpect(status().isOk());
  }

  @Test
  @DisplayName("Lỗi thu hồi refresh token rollback mật khẩu, authVersion và token khôi phục")
  void shouldRollBackAllCredentialChangesWhenSessionRevocationFails() throws Exception {
    // Given
    var session = login.execute(new LoginCommand(IdentityAccountFixture.email(USER_ID), PASSWORD));
    var before = jdbc.queryForMap("SELECT * FROM users WHERE id = ?", USER_ID);
    jdbc.execute(
        """
        CREATE FUNCTION identity_change_password_fault() RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN
          IF NEW.user_id = '1d300000-0000-4000-8000-000000000001'::uuid AND NEW.revoked THEN
            RAISE EXCEPTION 'identity password revocation fault';
          END IF;
          RETURN NEW;
        END;
        $$
        """);
    jdbc.execute(
        """
        CREATE TRIGGER identity_change_password_fault BEFORE UPDATE ON refresh_tokens
        FOR EACH ROW EXECUTE FUNCTION identity_change_password_fault()
        """);

    // When / Then
    assertThatThrownBy(
            () ->
                changePassword.execute(new ChangePasswordCommand(USER_ID, PASSWORD, NEW_PASSWORD)))
        .isInstanceOf(DataAccessException.class)
        .hasStackTraceContaining("identity password revocation fault");
    assertThat(jdbc.queryForMap("SELECT * FROM users WHERE id = ?", USER_ID)).isEqualTo(before);
    assertThat(
            jdbc.queryForObject(
                "SELECT revoked FROM password_reset_tokens WHERE id = ?", Boolean.class, RESET_ID))
        .isFalse();
    assertThat(
            jdbc.queryForList(
                "SELECT revoked FROM refresh_tokens WHERE user_id = ?", Boolean.class, USER_ID))
        .containsExactly(false);
    getProfile(session.accessToken()).andExpect(status().isOk());
  }

  private ResultActions getProfile(String accessToken) throws Exception {
    return mvc.perform(
        get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken));
  }
}
