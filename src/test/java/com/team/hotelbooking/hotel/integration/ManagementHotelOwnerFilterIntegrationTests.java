package com.team.hotelbooking.hotel.integration;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.team.hotelbooking.support.config.TestcontainersConfiguration;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@DisplayName("Admin lọc khách sạn theo owner trước khi phân trang")
class ManagementHotelOwnerFilterIntegrationTests {
  private static final String PATH = "/api/v1/management/hotels";
  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  UUID admin, owner, otherOwner, staff, customer;
  final List<UUID> hotelIds = new ArrayList<>();
  final List<UUID> userIds = new ArrayList<>();

  @BeforeEach
  void setUp() {
    admin = user("ADMIN");
    owner = user("HOTEL_OWNER");
    otherOwner = user("HOTEL_OWNER");
    staff = user("CUSTOMER");
    customer = user("CUSTOMER");
    hotel(owner, "ACTIVE");
    hotel(owner, "DRAFT");
    hotel(owner, "SUSPENDED");
    hotel(otherOwner, "ACTIVE");
    jdbc.update(
        "INSERT INTO hotel_members(hotel_id,user_id,role,is_active) VALUES (?,?,'RECEPTIONIST',true)",
        hotelIds.getFirst(),
        staff);
  }

  @AfterEach
  void cleanup() {
    // Dọn đúng fixture của test, không để ảnh hưởng tổng số khách sạn ở các nhóm khác.
    for (UUID id : hotelIds) jdbc.update("DELETE FROM hotels WHERE id=?", id);
    for (UUID id : userIds) {
      jdbc.update("DELETE FROM user_roles WHERE user_id=?", id);
      jdbc.update("DELETE FROM users WHERE id=?", id);
    }
    hotelIds.clear();
    userIds.clear();
  }

  @Test
  void shouldFilterOwnerBeforePaginationAndKeepAllHotelStatuses() throws Exception {
    var page0 =
        data(
            list(admin, "ADMIN", owner, 0, 2)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.content", hasSize(2)))
                .andExpect(jsonPath("$.data.first").value(true))
                .andExpect(jsonPath("$.data.last").value(false)));
    var page1 =
        data(
            list(admin, "ADMIN", owner, 1, 2)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.content", hasSize(1)))
                .andExpect(jsonPath("$.data.last").value(true)));
    var found = new ArrayList<String>();
    var states = new ArrayList<String>();
    for (var page : List.of(page0, page1))
      for (var item : page.path("content")) {
        assertThat(item.path("ownerId").asText()).isEqualTo(owner.toString());
        assertThat(item.path("accessLevel").asText()).isEqualTo("ADMIN");
        found.add(item.path("id").asText());
        states.add(item.path("status").asText());
      }
    assertThat(found)
        .containsExactlyInAnyOrderElementsOf(
            hotelIds.subList(0, 3).stream().map(UUID::toString).toList());
    assertThat(states).containsExactlyInAnyOrder("ACTIVE", "DRAFT", "SUSPENDED");
    list(admin, "ADMIN", owner, 2, 2)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(3))
        .andExpect(jsonPath("$.data.content", hasSize(0)));
  }

  @Test
  void shouldSwitchOwnersAndExcludeHotelsWhereTargetIsOnlyAStaffMember() throws Exception {
    list(admin, "ADMIN", otherOwner, 0, 20)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.content[0].id").value(hotelIds.getLast().toString()));
    list(admin, "ADMIN", staff, 0, 20)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(0))
        .andExpect(jsonPath("$.data.content", hasSize(0)));
  }

  @Test
  void shouldReturnEmptyPageForUnknownOwnerInsteadOfFallingBackToAllHotels() throws Exception {
    list(admin, "ADMIN", UUID.randomUUID(), 0, 20)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(0))
        .andExpect(jsonPath("$.data.totalPages").value(0))
        .andExpect(jsonPath("$.data.content", hasSize(0)));
  }

  @Test
  void shouldKeepUnfilteredAdminOwnerAndStaffScopes() throws Exception {
    long total = jdbc.queryForObject("SELECT count(*) FROM hotels", Long.class);
    mvc.perform(get(PATH).with(actor(admin, "ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(total));
    mvc.perform(get(PATH).with(actor(owner, "HOTEL_OWNER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(3));
    mvc.perform(get(PATH).with(actor(staff, "CUSTOMER")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.content[0].id").value(hotelIds.getFirst().toString()))
        .andExpect(jsonPath("$.data.content[0].accessLevel").value("RECEPTIONIST"));
  }

  @Test
  void shouldRejectOwnerAndStaffUsingTheAdminOnlyFilterEvenWithForgedJwtRole() throws Exception {
    list(owner, "HOTEL_OWNER", owner, 0, 20).andExpect(status().isForbidden());
    list(owner, "HOTEL_OWNER", otherOwner, 0, 20).andExpect(status().isForbidden());
    list(staff, "CUSTOMER", owner, 0, 20).andExpect(status().isForbidden());
    list(customer, "ADMIN", owner, 0, 20).andExpect(status().isForbidden());
    list(owner, "ADMIN", otherOwner, 0, 20).andExpect(status().isForbidden());
    mvc.perform(get(PATH).param("ownerId", owner.toString())).andExpect(status().isUnauthorized());
  }

  @Test
  void shouldCheckCurrentAdminAccountStatusVerificationAndRole() throws Exception {
    jdbc.update("UPDATE users SET status='inactive' WHERE id=?", admin);
    list(admin, "ADMIN", owner, 0, 20).andExpect(status().isForbidden());
    jdbc.update("UPDATE users SET status='active',email_verified_at=NULL WHERE id=?", admin);
    list(admin, "ADMIN", owner, 0, 20).andExpect(status().isForbidden());
    jdbc.update("UPDATE users SET email_verified_at=now() WHERE id=?", admin);
    jdbc.update("DELETE FROM user_roles WHERE user_id=?", admin);
    list(admin, "ADMIN", owner, 0, 20).andExpect(status().isForbidden());
  }

  @Test
  void shouldValidateOwnerIdAndPagination() throws Exception {
    mvc.perform(get(PATH).param("ownerId", "not-a-uuid").with(actor(admin, "ADMIN")))
        .andExpect(status().isBadRequest());
    list(admin, "ADMIN", owner, -1, 20).andExpect(status().isBadRequest());
    list(admin, "ADMIN", owner, 0, 0).andExpect(status().isBadRequest());
    list(admin, "ADMIN", owner, 0, 101).andExpect(status().isBadRequest());
  }

  private ResultActions list(UUID actor, String role, UUID filter, int page, int size)
      throws Exception {
    return mvc.perform(
        get(PATH)
            .param("ownerId", filter.toString())
            .param("page", String.valueOf(page))
            .param("size", String.valueOf(size))
            .with(actor(actor, role)));
  }

  private JsonNode data(ResultActions response) throws Exception {
    return JsonMapper.builder()
        .build()
        .readTree(response.andReturn().getResponse().getContentAsString())
        .path("data");
  }

  private JwtRequestPostProcessor actor(UUID id, String role) {
    return jwt()
        .jwt(token -> token.subject(id.toString()))
        .authorities(new SimpleGrantedAuthority("ROLE_" + role));
  }

  private UUID user(String role) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO users(id,email,password_hash,full_name,phone,status,email_verified_at) VALUES (?,?,'unused','Owner filter',?,'active',now())",
        id,
        id + "@owner-filter.test",
        "+" + Math.abs(id.getMostSignificantBits() % 9000000000000000L));
    jdbc.update(
        "INSERT INTO user_roles(user_id,role_id) SELECT ?,id FROM roles WHERE role_key=?",
        id,
        role);
    userIds.add(id);
    return id;
  }

  private void hotel(UUID ownerId, String status) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO hotels(id,owner_user_id,city_id,name,slug,address,status,created_at,updated_at) VALUES (?,?,'822cafba-73f6-4ec0-bae7-71804535cae3','Owner filter',?,'Da Nang',?::hotel_status__t,'2035-01-01T00:00:00Z','2035-01-01T00:00:00Z')",
        id,
        ownerId,
        "owner-filter-" + id,
        status);
    hotelIds.add(id);
  }
}
