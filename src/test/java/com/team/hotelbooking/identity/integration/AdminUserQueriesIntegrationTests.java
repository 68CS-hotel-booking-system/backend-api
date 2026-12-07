package com.team.hotelbooking.identity.integration;

import static com.team.hotelbooking.identity.integration.IdentityAccountFixture.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

import com.team.hotelbooking.identity.application.command.ListAdminUsersQuery;
import com.team.hotelbooking.identity.application.port.PasswordHasher;
import com.team.hotelbooking.identity.application.result.AdminUserResult;
import com.team.hotelbooking.identity.application.result.RoleResult;
import com.team.hotelbooking.identity.application.usecase.ListAdminUsersUseCase;
import com.team.hotelbooking.identity.application.usecase.ListRolesUseCase;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.shared.pagination.PageQuery;
import com.team.hotelbooking.support.config.TestcontainersConfiguration;
import java.sql.Timestamp;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Tag("identity-administration")
@DisplayName("Truy vấn tài khoản và vai trò quản trị qua PostgreSQL thật")
class AdminUserQueriesIntegrationTests {
  private static final String CATALOG_MARKER = "identity-catalog-1d500 ";
  private static final UUID ADMIN_ID = UUID.fromString("1d500000-0000-4000-8000-000000000001");
  private static final UUID OWNER_ID = UUID.fromString("1d500000-0000-4000-8000-000000000002");
  private static final UUID SECOND_OWNER_ID =
      UUID.fromString("1d500000-0000-4000-8000-000000000003");
  private static final UUID CUSTOMER_ID = UUID.fromString("1d500000-0000-4000-8000-000000000004");
  private static final UUID DELETED_ID = UUID.fromString("1d500000-0000-4000-8000-000000000005");
  private static final UUID BANNED_OWNER_ID =
      UUID.fromString("1d500000-0000-4000-8000-000000000006");
  @Autowired private ListAdminUsersUseCase listUsers;
  @Autowired private ListRolesUseCase listRoles;
  @Autowired private PasswordHasher passwords;
  @Autowired private JdbcTemplate jdbc;
  @MockitoBean private Clock clock;
  private IdentityAccountFixture fixture;

  @BeforeEach
  void seedSearchCatalog() {
    given(clock.instant()).willReturn(NOW);
    given(clock.getZone()).willReturn(ZoneOffset.UTC);
    fixture = new IdentityAccountFixture(jdbc, passwords);
    fixture.verifiedUser(ADMIN_ID, "+84985555001", "ADMIN", "CUSTOMER");
    fixture.verifiedUser(OWNER_ID, "+84985555002", "HOTEL_OWNER", "CUSTOMER");
    fixture.verifiedUser(SECOND_OWNER_ID, "+84985555003", "HOTEL_OWNER", "CUSTOMER");
    fixture.verifiedUser(CUSTOMER_ID, "+84985555004", "CUSTOMER");
    fixture.verifiedUser(DELETED_ID, "+84985555005", "HOTEL_OWNER", "CUSTOMER");
    fixture.verifiedUser(BANNED_OWNER_ID, "+84985555006", "HOTEL_OWNER", "CUSTOMER");
    jdbc.update(
        "UPDATE users SET full_name = 'Chủ 100%_!', created_at = ? WHERE id = ?",
        Timestamp.from(NOW.minusSeconds(100)), OWNER_ID);
    jdbc.update(
        "UPDATE users SET full_name = 'Chủ khác', created_at = ? WHERE id = ?",
        Timestamp.from(NOW.minusSeconds(60)),
        SECOND_OWNER_ID);
    jdbc.update(
        "UPDATE users SET full_name = 'Chủ 100abcZ!', created_at = ? WHERE id = ?",
        Timestamp.from(NOW.minusSeconds(80)),
        CUSTOMER_ID);
    jdbc.update(
        "UPDATE users SET status = 'banned', created_at = ? WHERE id = ?",
        Timestamp.from(NOW.minusSeconds(80)),
        BANNED_OWNER_ID);
    jdbc.update(
        "UPDATE users SET full_name = 'Chủ 100%_!', is_deleted = true WHERE id = ?", DELETED_ID);
    jdbc.update(
        "UPDATE users SET full_name = ? || full_name WHERE id IN (?, ?, ?, ?, ?, ?)",
        CATALOG_MARKER,
        ADMIN_ID,
        OWNER_ID,
        SECOND_OWNER_ID,
        CUSTOMER_ID,
        DELETED_ID,
        BANNED_OWNER_ID);
  }

  @AfterEach
  void removeSearchCatalog() {
    jdbc.update("DELETE FROM roles WHERE role_key = 'IT_INACTIVE_IDENTITY'");
    fixture.removeUsers(
        ADMIN_ID, OWNER_ID, SECOND_OWNER_ID, CUSTOMER_ID, DELETED_ID, BANNED_OWNER_ID);
  }

  @Test
  @DisplayName("Tìm kiếm coi %, _ và ! là ký tự thường và loại tài khoản đã xóa")
  void shouldSearchLiteralCharactersWhenKeywordContainsSqlWildcards() {
    // Given
    var query =
        new ListAdminUsersQuery(
            ADMIN_ID,
            CATALOG_MARKER + "Chủ 100%_!",
            null,
            null,
            null,
            null,
            "createdAt,asc",
            new PageQuery(0, 10));

    // When
    var result = listUsers.execute(query);

    // Then
    assertThat(result.content()).extracting(AdminUserResult::id).containsExactly(OWNER_ID);
    assertThat(result.totalElements()).isEqualTo(1L);
  }

  @Test
  @DisplayName("Lọc theo vai trò, trạng thái và khoảng ngày không bao gồm đúng mốc kết thúc")
  void shouldApplyAllFiltersWhenSearchingOwnerAccountsWithinDateRange() {
    // Given
    var query =
        new ListAdminUsersQuery(
            ADMIN_ID,
            CATALOG_MARKER,
            "active",
            "HOTEL_OWNER",
            NOW.minusSeconds(100),
            NOW.minusSeconds(60),
            "createdAt,asc",
            new PageQuery(0, 10));

    // When
    var result = listUsers.execute(query);

    // Then
    assertThat(result.content()).extracting(AdminUserResult::id).containsExactly(OWNER_ID);
    assertThat(result.content().getFirst().roles()).containsExactly("CUSTOMER", "HOTEL_OWNER");
  }

  @Test
  @DisplayName(
      "Tài khoản cùng thời gian tạo được phân trang ổn định theo ID, không lặp hoặc mất dòng")
  void shouldKeepStablePagesWhenCreationTimesAreEqual() {
    // Given
    jdbc.update(
        "UPDATE users SET created_at = ? WHERE id = ?",
        Timestamp.from(NOW.minusSeconds(100)),
        SECOND_OWNER_ID);
    var firstQuery =
        new ListAdminUsersQuery(
            ADMIN_ID,
            CATALOG_MARKER,
            "active",
            "HOTEL_OWNER",
            null,
            null,
            "createdAt,asc",
            new PageQuery(0, 1));
    var secondQuery =
        new ListAdminUsersQuery(
            ADMIN_ID,
            CATALOG_MARKER,
            "active",
            "HOTEL_OWNER",
            null,
            null,
            "createdAt,asc",
            new PageQuery(1, 1));

    // When
    var first = listUsers.execute(firstQuery);
    var second = listUsers.execute(secondQuery);

    // Then
    assertThat(first.content()).extracting(AdminUserResult::id).containsExactly(OWNER_ID);
    assertThat(second.content()).extracting(AdminUserResult::id).containsExactly(SECOND_OWNER_ID);
    assertThat(first.totalElements()).isEqualTo(2L);
    assertThat(first.totalPages()).isEqualTo(2);
    assertThat(first.first()).isTrue();
    assertThat(first.last()).isFalse();
    assertThat(second.page()).isEqualTo(1);
    assertThat(second.last()).isTrue();
  }

  @Test
  @DisplayName("Danh mục vai trò chỉ trả vai trò đang hoạt động theo thứ tự roleKey")
  void shouldHideInactiveRolesWhenAdministratorReadsRoleCatalog() {
    // Given
    jdbc.update(
        "INSERT INTO roles (role_key, role_name, is_active) VALUES ('IT_INACTIVE_IDENTITY', 'Vai trò kiểm thử', false)");

    // When
    var result = listRoles.execute(ADMIN_ID);

    // Then
    assertThat(result)
        .extracting(RoleResult::roleKey)
        .contains("ADMIN", "CUSTOMER", "HOTEL_OWNER")
        .doesNotContain("IT_INACTIVE_IDENTITY")
        .isSorted();
  }

  @Test
  @DisplayName("Khách hàng không được truy vấn danh sách tài khoản quản trị")
  void shouldRejectUserSearchWhenActorIsCustomer() {
    // Given
    var query =
        new ListAdminUsersQuery(
            CUSTOMER_ID, null, null, null, null, null, null, new PageQuery(0, 10));

    // When / Then
    assertThatThrownBy(() -> listUsers.execute(query))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.ACCESS_DENIED));
  }

  @Test
  @DisplayName("Khách hàng không được truy vấn danh mục vai trò quản trị")
  void shouldRejectRoleCatalogWhenActorIsCustomer() {
    // When / Then
    assertThatThrownBy(() -> listRoles.execute(CUSTOMER_ID))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.ACCESS_DENIED));
  }
}
