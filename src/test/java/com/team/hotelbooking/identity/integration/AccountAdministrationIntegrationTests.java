package com.team.hotelbooking.identity.integration;

import static com.team.hotelbooking.identity.integration.IdentityAccountFixture.NOW;
import static com.team.hotelbooking.identity.integration.IdentityAccountFixture.PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.team.hotelbooking.identity.application.command.GrantRoleCommand;
import com.team.hotelbooking.identity.application.command.LoginCommand;
import com.team.hotelbooking.identity.application.command.RevokeRoleCommand;
import com.team.hotelbooking.identity.application.command.UpdateUserStatusCommand;
import com.team.hotelbooking.identity.application.port.PasswordHasher;
import com.team.hotelbooking.identity.application.result.UserRolesResult;
import com.team.hotelbooking.identity.application.usecase.GrantRoleUseCase;
import com.team.hotelbooking.identity.application.usecase.LoginUseCase;
import com.team.hotelbooking.identity.application.usecase.RevokeRoleUseCase;
import com.team.hotelbooking.identity.application.usecase.UpdateUserStatusUseCase;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.support.config.TestcontainersConfiguration;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
@Tag("identity-administration")
@DisplayName("Trạng thái và vai trò qua HTTP, JWT thật và transaction PostgreSQL")
class AccountAdministrationIntegrationTests {
  private static final UUID ADMIN_ID = UUID.fromString("1d400000-0000-4000-8000-000000000001");
  private static final UUID SECOND_ADMIN_ID =
      UUID.fromString("1d400000-0000-4000-8000-000000000002");
  private static final UUID USER_ID = UUID.fromString("1d400000-0000-4000-8000-000000000003");
  @Autowired private LoginUseCase login;
  @Autowired private GrantRoleUseCase grant;
  @Autowired private RevokeRoleUseCase revoke;
  @Autowired private UpdateUserStatusUseCase updateStatus;
  @Autowired private PasswordHasher passwords;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private MockMvc mvc;
  @MockitoBean private Clock clock;
  private IdentityAccountFixture fixture;
  private int adminRoleId;
  private int ownerRoleId;

  @BeforeEach
  void seedAccounts() {
    given(clock.instant()).willReturn(NOW);
    given(clock.getZone()).willReturn(ZoneOffset.UTC);
    fixture = new IdentityAccountFixture(jdbc, passwords);
    fixture.verifiedUser(ADMIN_ID, "+84984444001", "ADMIN", "CUSTOMER");
    fixture.verifiedUser(SECOND_ADMIN_ID, "+84984444002", "ADMIN", "CUSTOMER");
    fixture.verifiedUser(USER_ID, "+84984444003", "CUSTOMER");
    adminRoleId =
        jdbc.queryForObject("SELECT id FROM roles WHERE role_key = 'ADMIN'", Integer.class);
    ownerRoleId =
        jdbc.queryForObject("SELECT id FROM roles WHERE role_key = 'HOTEL_OWNER'", Integer.class);
  }

  @AfterEach
  void removeFaultInjectionAndAccounts() {
    jdbc.execute("DROP TRIGGER IF EXISTS identity_status_fault ON refresh_tokens");
    jdbc.execute("DROP FUNCTION IF EXISTS identity_status_fault()");
    fixture.removeUsers(ADMIN_ID, SECOND_ADMIN_ID, USER_ID);
  }

  @Test
  @Tag("identity-roles")
  @DisplayName("Cùng JWT phải dùng quyền hiện tại trong DB sau khi cấp rồi thu hồi ADMIN")
  void shouldApplyCurrentDatabaseRolesWhenAdministratorChangesAssignments() throws Exception {
    // Given
    String adminToken =
        login
            .execute(new LoginCommand(IdentityAccountFixture.email(ADMIN_ID), PASSWORD))
            .accessToken();
    String userToken =
        login
            .execute(new LoginCommand(IdentityAccountFixture.email(USER_ID), PASSWORD))
            .accessToken();
    String rolesPath = "/api/v1/admin/users/" + USER_ID + "/roles";
    mvc.perform(get(rolesPath).header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
        .andExpect(status().isForbidden());

    // When
    ResultActions granted =
        mvc.perform(
            put(rolesPath + "/" + adminRoleId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken));

    // Then
    granted
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.userId").value(USER_ID.toString()))
        .andExpect(jsonPath("$.data.roles[0]").value("ADMIN"))
        .andExpect(jsonPath("$.data.roles[1]").value("CUSTOMER"));
    assertThat(assignedRoleCount(USER_ID, adminRoleId)).isEqualTo(1L);
    mvc.perform(get(rolesPath).header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
        .andExpect(status().isOk());
    mvc.perform(
            delete(rolesPath + "/" + adminRoleId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.roles[0]").value("CUSTOMER"))
        .andExpect(jsonPath("$.data.roles.length()").value(1));
    assertThat(assignedRoleCount(USER_ID, adminRoleId)).isZero();
    mvc.perform(get(rolesPath).header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
        .andExpect(status().isForbidden());
  }

  @Test
  @Tag("identity-status")
  @DisplayName("Khóa tài khoản lưu lịch sử, tăng version và authVersion, thu hồi phiên và JWT cũ")
  void shouldCommitAuditAndInvalidateSessionsWhenAccountIsBanned() throws Exception {
    // Given
    String adminToken =
        login
            .execute(new LoginCommand(IdentityAccountFixture.email(ADMIN_ID), PASSWORD))
            .accessToken();
    String userToken =
        login
            .execute(new LoginCommand(IdentityAccountFixture.email(USER_ID), PASSWORD))
            .accessToken();
    login.execute(new LoginCommand(IdentityAccountFixture.email(USER_ID), PASSWORD, true));
    mvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
        .andExpect(status().isOk());

    // When
    ResultActions response = changeStatus(adminToken, 0);

    // Then
    response
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.id").value(USER_ID.toString()))
        .andExpect(jsonPath("$.data.status").value("banned"))
        .andExpect(jsonPath("$.data.version").value(1));
    assertThat(
            jdbc.queryForMap(
                "SELECT status::text, auth_version, version FROM users WHERE id = ?", USER_ID))
        .containsEntry("status", "banned")
        .containsEntry("auth_version", 4L)
        .containsEntry("version", 1L);
    assertThat(
            jdbc.queryForMap(
                "SELECT actor_id, previous_status, new_status, reason FROM user_status_changes WHERE user_id = ?",
                USER_ID))
        .containsEntry("actor_id", ADMIN_ID)
        .containsEntry("previous_status", "active")
        .containsEntry("new_status", "banned")
        .containsEntry("reason", "Vi phạm điều khoản");
    assertThat(
            jdbc.queryForObject(
                    "SELECT changed_at FROM user_status_changes WHERE user_id = ?",
                    Timestamp.class,
                    USER_ID)
                .toInstant())
        .isEqualTo(NOW);
    assertThat(
            jdbc.queryForList(
                "SELECT revoked FROM refresh_tokens WHERE user_id = ?", Boolean.class, USER_ID))
        .hasSize(2)
        .containsOnly(true);
    mvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken))
        .andExpect(status().isUnauthorized());
    assertThat(
            jdbc.queryForList(
                "SELECT revoked FROM refresh_tokens WHERE user_id = ?", Boolean.class, ADMIN_ID))
        .containsExactly(false);
  }

  @Test
  @Tag("identity-status")
  @DisplayName("Version cũ trả 409 và không tạo lịch sử hay thu hồi phiên")
  void shouldPreserveStatusAndSessionsWhenExpectedVersionIsStale() throws Exception {
    // Given
    String adminToken =
        login
            .execute(new LoginCommand(IdentityAccountFixture.email(ADMIN_ID), PASSWORD))
            .accessToken();
    login.execute(new LoginCommand(IdentityAccountFixture.email(USER_ID), PASSWORD));
    var before = jdbc.queryForMap("SELECT * FROM users WHERE id = ?", USER_ID);

    // When
    ResultActions response = changeStatus(adminToken, 1);

    // Then
    response
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("STALE_USER_VERSION"));
    assertThat(jdbc.queryForMap("SELECT * FROM users WHERE id = ?", USER_ID)).isEqualTo(before);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM user_status_changes WHERE user_id = ?", Long.class, USER_ID))
        .isZero();
    assertThat(
            jdbc.queryForList(
                "SELECT revoked FROM refresh_tokens WHERE user_id = ?", Boolean.class, USER_ID))
        .containsExactly(false);
  }

  @Test
  @Tag("identity-status")
  @DisplayName("Lỗi thu hồi phiên rollback cả trạng thái, version và lịch sử thay đổi")
  void shouldRollBackStatusAndAuditWhenSessionRevocationFails() {
    // Given
    login.execute(new LoginCommand(IdentityAccountFixture.email(USER_ID), PASSWORD));
    var before = jdbc.queryForMap("SELECT * FROM users WHERE id = ?", USER_ID);
    jdbc.execute(
        """
        CREATE FUNCTION identity_status_fault() RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN
          IF NEW.user_id = '1d400000-0000-4000-8000-000000000003'::uuid AND NEW.revoked THEN
            RAISE EXCEPTION 'identity status revocation fault';
          END IF;
          RETURN NEW;
        END;
        $$
        """);
    jdbc.execute(
        """
        CREATE TRIGGER identity_status_fault BEFORE UPDATE ON refresh_tokens
        FOR EACH ROW EXECUTE FUNCTION identity_status_fault()
        """);

    // When / Then
    assertThatThrownBy(
            () ->
                updateStatus.execute(
                    new UpdateUserStatusCommand(ADMIN_ID, USER_ID, "banned", "Vi phạm", 0)))
        .isInstanceOf(DataAccessException.class)
        .hasStackTraceContaining("identity status revocation fault");
    assertThat(jdbc.queryForMap("SELECT * FROM users WHERE id = ?", USER_ID)).isEqualTo(before);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM user_status_changes WHERE user_id = ?", Long.class, USER_ID))
        .isZero();
    assertThat(
            jdbc.queryForList(
                "SELECT revoked FROM refresh_tokens WHERE user_id = ?", Boolean.class, USER_ID))
        .containsExactly(false);
  }

  @Test
  @Tag("identity-roles")
  @DisplayName("Hai yêu cầu cấp cùng vai trò đồng thời chỉ tạo một assignment")
  void shouldPersistOneAssignmentWhenSameRoleIsGrantedConcurrently() throws Exception {
    // Given
    var command = new GrantRoleCommand(ADMIN_ID, USER_ID, ownerRoleId);

    // When
    List<UserRolesResult> results =
        race(List.of(() -> grant.execute(command), () -> grant.execute(command)));

    // Then
    assertThat(results)
        .hasSize(2)
        .allSatisfy(
            result -> {
              assertThat(result.userId()).isEqualTo(USER_ID);
              assertThat(result.roles()).containsExactly("CUSTOMER", "HOTEL_OWNER");
            });
    assertThat(assignedRoleCount(USER_ID, ownerRoleId)).isEqualTo(1L);
    assertThat(
            jdbc.queryForObject(
                    "SELECT assigned_at FROM user_roles WHERE user_id = ? AND role_id = ?",
                    Timestamp.class,
                    USER_ID,
                    ownerRoleId)
                .toInstant())
        .isEqualTo(NOW);
  }

  @Test
  @Tag("identity-roles")
  @Tag("identity-status")
  @DisplayName("Hai admin đồng thời khóa và thu hồi quyền nhau phải giữ một admin hoạt động")
  void shouldKeepOneAdministratorWhenStatusChangeRacesWithRoleRevocation() throws Exception {
    // Given
    assertThat(activeFixtureAdministrators()).isEqualTo(2L);

    // When
    List<String> outcomes =
        race(
            List.of(
                () ->
                    outcome(
                        () ->
                            revoke.execute(
                                new RevokeRoleCommand(ADMIN_ID, SECOND_ADMIN_ID, adminRoleId))),
                () ->
                    outcome(
                        () ->
                            updateStatus.execute(
                                new UpdateUserStatusCommand(
                                    SECOND_ADMIN_ID, ADMIN_ID, "banned", null, 0)))));

    // Then
    assertThat(outcomes).hasSize(2).contains("OK");
    assertThat(outcomes)
        .filteredOn(result -> !"OK".equals(result))
        .singleElement()
        .isIn("ACCESS_DENIED", "ACCOUNT_LOCKED");
    assertThat(activeFixtureAdministrators()).isEqualTo(1L);
  }

  private ResultActions changeStatus(String token, long expectedVersion) throws Exception {
    return mvc.perform(
        put("/api/v1/admin/users/" + USER_ID + "/status")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
            {"status":"banned","reason":"  Vi phạm điều khoản  ","expectedVersion":%d}
            """
                    .formatted(expectedVersion)));
  }

  private long assignedRoleCount(UUID userId, int roleId) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM user_roles WHERE user_id = ? AND role_id = ?",
        Long.class,
        userId,
        roleId);
  }

  private long activeFixtureAdministrators() {
    return jdbc.queryForObject(
        """
        SELECT count(*) FROM users u
        JOIN user_roles ur ON ur.user_id = u.id
        JOIN roles r ON r.id = ur.role_id
        WHERE u.id IN (?, ?) AND u.status = 'active' AND u.email_verified_at IS NOT NULL
          AND u.is_deleted = false AND r.role_key = 'ADMIN' AND r.is_active = true
        """,
        Long.class,
        ADMIN_ID,
        SECOND_ADMIN_ID);
  }

  private static String outcome(Callable<?> action) throws Exception {
    try {
      action.call();
      return "OK";
    } catch (IdentityException error) {
      return error.code().name();
    }
  }

  private static <T> List<T> race(List<Callable<T>> actions) throws Exception {
    var executor = Executors.newFixedThreadPool(actions.size());
    var start = new CyclicBarrier(actions.size());
    try {
      List<Callable<T>> readyActions =
          actions.stream()
              .<Callable<T>>map(
                  action ->
                      () -> {
                        start.await(10, TimeUnit.SECONDS);
                        return action.call();
                      })
              .toList();
      var futures = executor.invokeAll(readyActions, 25, TimeUnit.SECONDS);
      List<T> results = new ArrayList<>();
      for (var future : futures) {
        results.add(future.get(1, TimeUnit.SECONDS));
      }
      return results;
    } finally {
      executor.shutdownNow();
      assertThat(executor.awaitTermination(5, TimeUnit.SECONDS))
          .as("Đóng worker tranh chấp")
          .isTrue();
    }
  }
}
