package com.team.hotelbooking.identity.application.usecase.impl;

import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.USER_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.team.hotelbooking.identity.application.command.RevokeRoleCommand;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.identity.domain.model.Role;
import com.team.hotelbooking.identity.domain.model.User;
import com.team.hotelbooking.identity.domain.repository.RoleRepository;
import com.team.hotelbooking.identity.domain.repository.UserRepository;
import com.team.hotelbooking.identity.domain.repository.UserRoleRepository;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@Tag("identity-roles")
@DisplayName("Thu hồi vai trò và bảo vệ quyền quản trị")
class RevokeRoleServiceTests {
  private static final UUID ADMIN_ID = UUID.fromString("1d000000-0000-4000-8000-000000000002");
  private static final Role OWNER_ROLE = new Role(3, "HOTEL_OWNER", "Chủ khách sạn", true);
  private static final Role ADMIN_ROLE = new Role(2, "ADMIN", "Quản trị", true);
  private static final RevokeRoleCommand COMMAND = new RevokeRoleCommand(ADMIN_ID, USER_ID, 3);
  @Mock private UserRepository users;
  @Mock private RoleRepository roles;
  @Mock private UserRoleRepository userRoles;
  private RevokeRoleService service;

  @BeforeEach
  void setUp() {
    service = new RevokeRoleService(users, roles, userRoles);
  }

  @Test
  @DisplayName("Thu hồi HOTEL_OWNER chỉ xóa vai trò được yêu cầu và giữ CUSTOMER")
  void shouldKeepOtherRolesWhenRequestedRoleIsRevoked() {
    // Given
    givenAdministrator(OWNER_ROLE);
    given(users.findByIdForUpdate(USER_ID))
        .willReturn(
            Optional.of(
                IdentityTestFixtures.activeUser(USER_ID, Set.of("CUSTOMER", "HOTEL_OWNER"))));

    // When
    var result = service.execute(COMMAND);

    // Then
    assertThat(result.userId()).isEqualTo(USER_ID);
    assertThat(result.roles()).containsExactly("CUSTOMER");
    verify(userRoles).remove(USER_ID, 3);
  }

  @Test
  @DisplayName("Thu hồi lại vai trò không còn gán không phát sinh thao tác xóa")
  void shouldReturnCurrentRolesWhenAssignmentIsAlreadyAbsent() {
    // Given
    givenAdministrator(OWNER_ROLE);
    given(users.findByIdForUpdate(USER_ID))
        .willReturn(Optional.of(IdentityTestFixtures.activeUser()));

    // When
    var result = service.execute(COMMAND);

    // Then
    assertThat(result.roles()).containsExactly("CUSTOMER");
    verifyNoInteractions(userRoles);
  }

  @Test
  @DisplayName("Vai trò CUSTOMER mặc định không thể bị thu hồi")
  void shouldRejectRevocationWhenRoleIsDefaultCustomer() {
    // Given
    givenAdministrator(new Role(1, "CUSTOMER", "Khách hàng", true));
    given(users.findByIdForUpdate(USER_ID))
        .willReturn(Optional.of(IdentityTestFixtures.activeUser()));

    // When / Then
    assertFailure(
        new RevokeRoleCommand(ADMIN_ID, USER_ID, 1),
        IdentityErrorCode.CUSTOMER_ROLE_REMOVAL_FORBIDDEN);
    verifyNoInteractions(userRoles);
  }

  @Nested
  @DisplayName("Bảo vệ vai trò ADMIN")
  class AdministratorProtection {
    @Test
    @DisplayName("Admin không thể tự thu hồi quyền quản trị của mình")
    void shouldRejectRevocationWhenAdministratorTargetsOwnAdminRole() {
      // Given
      givenAdministrator(ADMIN_ROLE);
      given(users.findByIdForUpdate(ADMIN_ID))
          .willReturn(
              Optional.of(IdentityTestFixtures.activeUser(ADMIN_ID, Set.of("CUSTOMER", "ADMIN"))));

      // When / Then
      assertFailure(
          new RevokeRoleCommand(ADMIN_ID, ADMIN_ID, 2),
          IdentityErrorCode.SELF_ADMIN_ROLE_REMOVAL_FORBIDDEN);
      verifyNoInteractions(userRoles);
    }

    @Test
    @DisplayName("Kết quả đếm chỉ còn một admin hoạt động phải chặn thu hồi quyền")
    void shouldPreserveAssignmentWhenOnlyOneActiveAdministratorIsReported() {
      // Given
      givenAdministrator(ADMIN_ROLE);
      given(users.findByIdForUpdate(USER_ID))
          .willReturn(
              Optional.of(IdentityTestFixtures.activeUser(USER_ID, Set.of("CUSTOMER", "ADMIN"))));
      given(userRoles.countActiveUsersByRoleId(2)).willReturn(1L);

      // When / Then
      assertFailure(
          new RevokeRoleCommand(ADMIN_ID, USER_ID, 2), IdentityErrorCode.LAST_ACTIVE_ADMIN);
      verify(userRoles, never()).remove(USER_ID, 2);
    }

    @Test
    @DisplayName("Có hai admin hoạt động cho phép thu hồi quyền của admin khác")
    void shouldRevokeAdminWhenAnotherActiveAdministratorRemains() {
      // Given
      givenAdministrator(ADMIN_ROLE);
      given(users.findByIdForUpdate(USER_ID))
          .willReturn(
              Optional.of(IdentityTestFixtures.activeUser(USER_ID, Set.of("CUSTOMER", "ADMIN"))));
      given(userRoles.countActiveUsersByRoleId(2)).willReturn(2L);

      // When
      var result = service.execute(new RevokeRoleCommand(ADMIN_ID, USER_ID, 2));

      // Then
      assertThat(result.roles()).containsExactly("CUSTOMER");
      verify(userRoles).remove(USER_ID, 2);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(
        value = User.Status.class,
        names = {"BANNED", "PENDING"})
    @DisplayName("Có thể dọn quyền ADMIN của tài khoản không thuộc nhóm admin hoạt động")
    void shouldRevokeAdminWhenTargetCannotLogIn(User.Status status) {
      // Given
      givenAdministrator(ADMIN_ROLE);
      User target = IdentityTestFixtures.activeUser(USER_ID, Set.of("CUSTOMER", "ADMIN"));
      given(users.findByIdForUpdate(USER_ID))
          .willReturn(Optional.of(IdentityTestFixtures.userWithStatus(target, status)));

      // When
      var result = service.execute(new RevokeRoleCommand(ADMIN_ID, USER_ID, 2));

      // Then
      assertThat(result.roles()).containsExactly("CUSTOMER");
      verify(userRoles).remove(USER_ID, 2);
      verify(userRoles, never()).countActiveUsersByRoleId(2);
    }
  }

  @ParameterizedTest(name = "Có bản ghi vai trò nhưng bị vô hiệu hóa: {0}")
  @ValueSource(booleans = {false, true})
  @DisplayName("Vai trò không tồn tại hoặc bị vô hiệu hóa bị từ chối")
  void shouldRejectRevocationWhenRoleIsUnavailable(boolean disabled) {
    // Given
    given(roles.findByIdForUpdate(3))
        .willReturn(
            disabled
                ? Optional.of(new Role(3, "HOTEL_OWNER", "Chủ khách sạn", false))
                : Optional.empty());

    // When / Then
    assertFailure(COMMAND, IdentityErrorCode.ROLE_UNAVAILABLE);
    verifyNoInteractions(users, userRoles);
  }

  @Test
  @DisplayName("Người gọi thiếu quyền ADMIN không được thu hồi vai trò")
  void shouldRejectRevocationWhenActorIsNotAdministrator() {
    // Given
    given(roles.findByIdForUpdate(3)).willReturn(Optional.of(OWNER_ROLE));
    given(users.findById(ADMIN_ID))
        .willReturn(Optional.of(IdentityTestFixtures.activeUser(ADMIN_ID, Set.of("CUSTOMER"))));

    // When / Then
    assertFailure(COMMAND, IdentityErrorCode.ACCESS_DENIED);
    verifyNoInteractions(userRoles);
  }

  @ParameterizedTest(name = "{0} → {1}")
  @CsvSource({"BANNED,ACCOUNT_LOCKED", "INACTIVE,ACCOUNT_LOCKED", "PENDING,EMAIL_NOT_VERIFIED"})
  @DisplayName("Admin bị khóa hoặc chưa xác minh không được thu hồi vai trò")
  void shouldRejectRevocationWhenAdministratorCannotLogIn(
      User.Status status, IdentityErrorCode expected) {
    // Given
    given(roles.findByIdForUpdate(3)).willReturn(Optional.of(OWNER_ROLE));
    User actor = IdentityTestFixtures.activeUser(ADMIN_ID, Set.of("ADMIN", "CUSTOMER"));
    given(users.findById(ADMIN_ID))
        .willReturn(Optional.of(IdentityTestFixtures.userWithStatus(actor, status)));

    // When / Then
    assertFailure(COMMAND, expected);
    verifyNoInteractions(userRoles);
  }

  @Test
  @DisplayName("Tài khoản đích không tồn tại không làm thay đổi assignment")
  void shouldRejectRevocationWhenTargetDoesNotExist() {
    // Given
    givenAdministrator(OWNER_ROLE);
    given(users.findByIdForUpdate(USER_ID)).willReturn(Optional.empty());

    // When / Then
    assertFailure(COMMAND, IdentityErrorCode.USER_NOT_FOUND);
    verifyNoInteractions(userRoles);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidCommands")
  @DisplayName("Thiếu định danh hoặc ID vai trò không hợp lệ bị từ chối trước khi đọc DB")
  void shouldRejectRevocationWhenCommandIsInvalid(String scenario, RevokeRoleCommand command) {
    // When / Then
    assertFailure(command, IdentityErrorCode.VALIDATION_FAILED);
    verifyNoInteractions(users, roles, userRoles);
  }

  private void givenAdministrator(Role role) {
    given(roles.findByIdForUpdate(role.id())).willReturn(Optional.of(role));
    given(users.findById(ADMIN_ID))
        .willReturn(
            Optional.of(IdentityTestFixtures.activeUser(ADMIN_ID, Set.of("ADMIN", "CUSTOMER"))));
  }

  private void assertFailure(RevokeRoleCommand command, IdentityErrorCode expected) {
    assertThatThrownBy(() -> service.execute(command))
        .isInstanceOfSatisfying(
            IdentityException.class, error -> assertThat(error.code()).isEqualTo(expected));
  }

  private static Stream<Arguments> invalidCommands() {
    return Stream.of(
        Arguments.of("Thiếu command", null),
        Arguments.of("Thiếu người thực hiện", new RevokeRoleCommand(null, USER_ID, 3)),
        Arguments.of("Thiếu tài khoản đích", new RevokeRoleCommand(ADMIN_ID, null, 3)),
        Arguments.of("Thiếu vai trò", new RevokeRoleCommand(ADMIN_ID, USER_ID, null)),
        Arguments.of("ID vai trò bằng 0", new RevokeRoleCommand(ADMIN_ID, USER_ID, 0)));
  }
}
