package com.team.hotelbooking.identity.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.team.hotelbooking.support.config.TestcontainersConfiguration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@Tag("UC-007")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@DisplayName("Hồ sơ cá nhân qua HTTP và PostgreSQL; principal được giả lập")
class UserProfileIntegrationTests {
  private static final UUID USER_ID = UUID.fromString("09f10000-0000-4000-8000-000000000001");
  private static final UUID OTHER_ID = UUID.fromString("09f10000-0000-4000-8000-000000000002");
  private static final String PATH = "/api/v1/users/me";
  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;

  @BeforeEach
  void seedProfiles() {
    insertUser(USER_ID, "+84961000001");
    insertUser(OTHER_ID, "+84961000002");
  }

  @AfterEach
  void removeOwnedProfiles() {
    jdbc.update("DELETE FROM user_roles WHERE user_id IN (?, ?)", USER_ID, OTHER_ID);
    jdbc.update("DELETE FROM users WHERE id IN (?, ?)", USER_ID, OTHER_ID);
  }

  @Test
  @DisplayName("Cập nhật chuẩn hóa tên/điện thoại, giữ nguyên định danh và quyền dùng phiên")
  void shouldSaveNormalizedProfileWithoutChangingIdentityOrSession() throws Exception {
    // Given
    var before = jdbc.queryForMap("SELECT * FROM users WHERE id = ?", USER_ID);
    String request = body("  Nguyễn Thành Đạt  ", "0961 000 003", 0);

    // When
    ResultActions response = update(request);

    // Then
    response
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.message").value("Cập nhật hồ sơ thành công."))
        .andExpect(jsonPath("$.data.id").value(USER_ID.toString()))
        .andExpect(jsonPath("$.data.fullName").value("Nguyễn Thành Đạt"))
        .andExpect(jsonPath("$.data.phone").value("+84961000003"))
        .andExpect(jsonPath("$.data.email").value(USER_ID + "@profile.test"))
        .andExpect(jsonPath("$.data.status").value("active"))
        .andExpect(jsonPath("$.data.emailVerified").value(true))
        .andExpect(jsonPath("$.data.roles[0]").value("CUSTOMER"))
        .andExpect(jsonPath("$.data.version").value(1))
        .andExpect(jsonPath("$.data.passwordHash").doesNotExist());
    var after = jdbc.queryForMap("SELECT * FROM users WHERE id = ?", USER_ID);
    assertThat(after)
        .containsEntry("full_name", "Nguyễn Thành Đạt")
        .containsEntry("phone", "+84961000003")
        .containsEntry("version", 1L);
    for (String field :
        List.of(
            "email",
            "password_hash",
            "status",
            "email_verified_at",
            "auth_version",
            "created_at")) {
      assertThat(after.get(field)).as(field).isEqualTo(before.get(field));
    }
    assertThat(
            jdbc.queryForObject("SELECT full_name FROM users WHERE id = ?", String.class, OTHER_ID))
        .isEqualTo("Hồ sơ ban đầu");
  }

  @Test
  @DisplayName("Đọc hồ sơ trả dữ liệu đã lưu và không lộ hash mật khẩu")
  void shouldReadOwnProfileWhenAuthenticated() throws Exception {
    // When
    ResultActions response =
        mvc.perform(get(PATH).with(jwt().jwt(token -> token.subject(USER_ID.toString()))));

    // Then
    response
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.id").value(USER_ID.toString()))
        .andExpect(jsonPath("$.data.phone").value("+84961000001"))
        .andExpect(jsonPath("$.data.passwordHash").doesNotExist());
  }

  @Test
  @DisplayName("Version mới cho phép lưu tiếp sau lần cập nhật trước")
  void shouldAcceptNextUpdateWhenExpectedVersionMatchesSavedVersion() throws Exception {
    // Given
    update(body("Lần đầu", "+84961000001", 0)).andExpect(status().isOk());

    // When
    ResultActions response = update(body("Lần tiếp theo", "+84961000001", 1));

    // Then
    response.andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(2));
    assertThat(
            jdbc.queryForObject("SELECT full_name FROM users WHERE id = ?", String.class, USER_ID))
        .isEqualTo("Lần tiếp theo");
  }

  @Test
  @DisplayName("Version cũ bị từ chối và không ghi đè hồ sơ đã lưu")
  void shouldRejectUpdateWhenExpectedVersionIsStale() throws Exception {
    // Given
    update(body("Tên đã lưu", "+84961000001", 0)).andExpect(status().isOk());

    // When
    ResultActions response = update(body("Tên từ tab cũ", "+84961000003", 0));

    // Then
    response
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("STALE_USER_VERSION"));
    assertThat(profile())
        .containsEntry("full_name", "Tên đã lưu")
        .containsEntry("phone", "+84961000001")
        .containsEntry("version", 1L);
  }

  @Test
  @DisplayName("Điện thoại trùng sau chuẩn hóa làm toàn bộ cập nhật bị từ chối")
  void shouldPreserveProfileWhenNormalizedPhoneBelongsToAnotherUser() throws Exception {
    // When
    ResultActions response = update(body("Không được lưu", "0961 000 002", 0));

    // Then
    response
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PHONE_ALREADY_USED"));
    assertOriginalProfile();
  }

  @Test
  @DisplayName("Lưu thông tin không thay đổi không tăng version")
  void shouldKeepVersionWhenNormalizedProfileIsUnchanged() throws Exception {
    // When
    ResultActions response = update(body("Hồ sơ ban đầu", "0961000001", 0));

    // Then
    response.andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(0));
    assertOriginalProfile();
  }

  @Test
  @DisplayName("Hai tab lưu cùng version: chỉ một thành công và DB giữ dữ liệu của tab thắng")
  void shouldPersistOnlyOneWriterWhenTwoTabsUpdateSameVersion() throws Exception {
    // Given
    var start = new CyclicBarrier(2);
    List<String> names = List.of("Tab thứ nhất", "Tab thứ hai");
    List<Callable<Integer>> writers =
        names.stream()
            .<Callable<Integer>>map(
                name ->
                    () -> {
                      start.await(5, TimeUnit.SECONDS);
                      return update(body(name, "+84961000001", 0))
                          .andReturn()
                          .getResponse()
                          .getStatus();
                    })
            .toList();
    List<Integer> statuses;

    // When
    try (var executor = Executors.newFixedThreadPool(2)) {
      var futures = executor.invokeAll(writers, 20, TimeUnit.SECONDS);
      try {
        statuses =
            List.of(
                futures.get(0).get(1, TimeUnit.SECONDS), futures.get(1).get(1, TimeUnit.SECONDS));
      } finally {
        executor.shutdownNow();
      }
    }

    // Then
    assertThat(statuses).containsExactlyInAnyOrder(200, 409);
    String winner = names.get(statuses.indexOf(200));
    assertThat(profile())
        .containsEntry("full_name", winner)
        .containsEntry("phone", "+84961000001")
        .containsEntry("version", 1L);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidProfiles")
  @DisplayName("Request sai trả 400 và không thay đổi hồ sơ")
  void shouldPreserveProfileWhenRequestIsInvalid(String scenario, String request) throws Exception {
    // When
    ResultActions response = update(request);

    // Then
    response
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    assertOriginalProfile();
  }

  @Test
  @DisplayName("Khách chưa đăng nhập không được cập nhật hồ sơ")
  void shouldRejectUpdateWhenAuthenticationIsMissing() throws Exception {
    // When
    ResultActions response =
        mvc.perform(
            put(PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body("Tên mới", "+84961000001", 0)));

    // Then
    response.andExpect(status().isUnauthorized());
    assertOriginalProfile();
  }

  @ParameterizedTest
  @ValueSource(strings = {"banned", "inactive", "pending"})
  @DisplayName("Tài khoản bị khóa hoặc chưa xác minh không được sửa hồ sơ")
  void shouldRejectUpdateWhenAccountIsUnavailable(String state) throws Exception {
    // Given
    jdbc.update("UPDATE users SET status = ?::user_status__t WHERE id = ?", state, USER_ID);

    // When
    ResultActions response = update(body("Tên mới", "+84961000001", 0));

    // Then
    response.andExpect(status().isForbidden());
    assertOriginalProfile();
  }

  private Map<String, Object> profile() {
    return jdbc.queryForMap("SELECT full_name, phone, version FROM users WHERE id = ?", USER_ID);
  }

  private void assertOriginalProfile() {
    assertThat(profile())
        .containsEntry("full_name", "Hồ sơ ban đầu")
        .containsEntry("phone", "+84961000001")
        .containsEntry("version", 0L);
  }

  private ResultActions update(String request) throws Exception {
    return mvc.perform(
        put(PATH)
            .with(jwt().jwt(token -> token.subject(USER_ID.toString())))
            .contentType(MediaType.APPLICATION_JSON)
            .content(request));
  }

  private static String body(String name, String phone, long version) {
    return """
        {"fullName":"%s","phone":"%s","expectedVersion":%d}
        """
        .formatted(name, phone, version);
  }

  private static Stream<Arguments> invalidProfiles() {
    return Stream.of(
        Arguments.of("Thiếu các trường bắt buộc", "{}"),
        Arguments.of("Họ tên chỉ chứa khoảng trắng", body(" ", "+84961000001", 0)),
        Arguments.of("Số điện thoại không hợp lệ", body("Tên mới", "invalid", 0)),
        Arguments.of(
            "Thiếu expectedVersion", "{\"fullName\":\"Tên mới\",\"phone\":\"0961000001\"}"),
        Arguments.of("Version âm", body("Tên mới", "+84961000001", -1)));
  }

  private void insertUser(UUID id, String phone) {
    jdbc.update(
        """
        INSERT INTO users (id, email, password_hash, full_name, phone, status,
                           email_verified_at, auth_version, version)
        VALUES (?, ?, 'preserved-password-hash', 'Hồ sơ ban đầu', ?, 'active',
                TIMESTAMPTZ '2026-12-01T00:00:00Z', 3, 0)
        """,
        id,
        id + "@profile.test",
        phone);
    jdbc.update(
        "INSERT INTO user_roles (user_id, role_id) SELECT ?, id FROM roles WHERE role_key = 'CUSTOMER'",
        id);
  }
}
