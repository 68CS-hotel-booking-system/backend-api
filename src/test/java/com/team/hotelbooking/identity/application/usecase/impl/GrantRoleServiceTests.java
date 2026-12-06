package com.team.hotelbooking.identity.application.usecase.impl;

import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.NOW;
import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.USER_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.team.hotelbooking.identity.application.command.GrantRoleCommand;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.identity.domain.model.Role;
import com.team.hotelbooking.identity.domain.model.User;
import com.team.hotelbooking.identity.domain.repository.RoleRepository;
import com.team.hotelbooking.identity.domain.repository.UserRepository;
import com.team.hotelbooking.identity.domain.repository.UserRoleRepository;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@Tag("identity-roles")
@DisplayName("Cấp vai trò cho tài khoản đã xác minh")
class GrantRoleServiceTests {
  private static final UUID ADMIN_ID = UUID.fromString("1d000000-0000-4000-8000-000000000002");
  private static final Role OWNER_ROLE = new Role(3, "HOTEL_OWNER", "Chủ khách sạn", true);
  private static final GrantRoleCommand COMMAND = new GrantRoleCommand(ADMIN_ID, USER_ID, 3);
  @Mock private UserRepository users;
  @Mock private RoleRepository roles;
  @Mock private UserRoleRepository userRoles;
  private GrantRoleService service;

  @BeforeEach
  void setUp() {
    service = new GrantRoleService(users, roles, userRoles, Clock.fixed(NOW, ZoneOffset.UTC));
  }

  @Test
  @DisplayName("Admin cấp quyền mới, giữ CUSTOMER và trả vai trò theo thứ tự ổn định")
  void shouldAddRequestedRoleWhenAdministratorAndTargetAreAvailable() {
    // Given
    givenAdministrator();
    given(users.findByIdForUpdate(USER_ID))
        .willReturn(Optional.of(IdentityTestFixtures.activeUser()));

    // When
    var result = service.execute(COMMAND);

    // Then
    assertThat(result.userId()).isEqualTo(USER_ID);
    assertThat(result.roles()).containsExactly("CUSTOMER", "HOTEL_OWNER");
    verify(userRoles).add(USER_ID, 3, NOW);
  }

  @Test
  @DisplayName("Cấp lại vai trò đã có không tạo thêm assignment")
  void shouldKeepExistingAssignmentWhenRoleHasAlreadyBeenGranted() {
    // Given
    givenAdministrator();
    given(users.findByIdForUpdate(USER_ID))
        .willReturn(
            Optional.of(
                IdentityTestFixtures.activeUser(USER_ID, Set.of("CUSTOMER", "HOTEL_OWNER"))));

    // When
    var result = service.execute(COMMAND);

    // Then
    assertThat(result.roles()).containsExactly("CUSTOMER", "HOTEL_OWNER");
    verifyNoInteractions(userRoles);
  }

  @ParameterizedTest(name = "Có bản ghi vai trò nhưng bị vô hiệu hóa: {0}")
  @ValueSource(booleans = {false, true})
  @DisplayName("Vai trò không tồn tại hoặc bị vô hiệu hóa không được cấp")
  void shouldRejectGrantWhenRoleIsUnavailable(boolean disabled) {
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
  @DisplayName("Người gọi không có ADMIN không được cấp vai trò")
  void shouldRejectGrantWhenActorIsNotAdministrator() {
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
  @DisplayName("Quyền ADMIN không cho phép bỏ qua trạng thái tài khoản người gọi")
  void shouldRejectGrantWhenAdministratorCannotLogIn(
      User.Status status, IdentityErrorCode expected) {
    // Given
    given(roles.findByIdForUpdate(3)).willReturn(Optional.of(OWNER_ROLE));
    User admin = IdentityTestFixtures.activeUser(ADMIN_ID, Set.of("ADMIN", "CUSTOMER"));
    given(users.findById(ADMIN_ID))
        .willReturn(Optional.of(IdentityTestFixtures.userWithStatus(admin, status)));

    // When / Then
    assertFailure(COMMAND, expected);
    verifyNoInteractions(userRoles);
  }

  @Test
  @DisplayName("Tài khoản đích không tồn tại không nhận assignment")
  void shouldRejectGrantWhenTargetDoesNotExist() {
    // Given
    givenAdministrator();
    given(users.findByIdForUpdate(USER_ID)).willReturn(Optional.empty());

    // When / Then
    assertFailure(COMMAND, IdentityErrorCode.USER_NOT_FOUND);
    verifyNoInteractions(userRoles);
  }

  @ParameterizedTest(name = "{0} → {1}")
  @CsvSource({"BANNED,ACCOUNT_LOCKED", "INACTIVE,ACCOUNT_LOCKED", "PENDING,EMAIL_NOT_VERIFIED"})
  @DisplayName("Tài khoản bị khóa hoặc chưa xác minh không được nhận vai trò mới")
  void shouldRejectGrantWhenTargetCannotLogIn(User.Status status, IdentityErrorCode expected) {
    // Given
    givenAdministrator();
    given(users.findByIdForUpdate(USER_ID))
        .willReturn(Optional.of(IdentityTestFixtures.userWithStatus(status)));

    // When / Then
    assertFailure(COMMAND, expected);
    verifyNoInteractions(userRoles);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidCommands")
  @DisplayName("Thiếu định danh hoặc ID vai trò không hợp lệ bị từ chối trước khi đọc DB")
  void shouldRejectGrantWhenCommandIsInvalid(String scenario, GrantRoleCommand command) {
    // When / Then
    assertFailure(command, IdentityErrorCode.VALIDATION_FAILED);
    verifyNoInteractions(users, roles, userRoles);
  }

  private void givenAdministrator() {
    given(roles.findByIdForUpdate(3)).willReturn(Optional.of(OWNER_ROLE));
    given(users.findById(ADMIN_ID))
        .willReturn(
            Optional.of(IdentityTestFixtures.activeUser(ADMIN_ID, Set.of("ADMIN", "CUSTOMER"))));
  }

  private void assertFailure(GrantRoleCommand command, IdentityErrorCode expected) {
    assertThatThrownBy(() -> service.execute(command))
        .isInstanceOfSatisfying(
            IdentityException.class, error -> assertThat(error.code()).isEqualTo(expected));
  }

  private static Stream<Arguments> invalidCommands() {
    return Stream.of(
        Arguments.of("Thiếu command", null),
        Arguments.of("Thiếu người thực hiện", new GrantRoleCommand(null, USER_ID, 3)),
        Arguments.of("Thiếu tài khoản đích", new GrantRoleCommand(ADMIN_ID, null, 3)),
        Arguments.of("Thiếu vai trò", new GrantRoleCommand(ADMIN_ID, USER_ID, null)),
        Arguments.of("ID vai trò bằng 0", new GrantRoleCommand(ADMIN_ID, USER_ID, 0)));
  }
}
