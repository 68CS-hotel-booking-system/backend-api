package com.team.hotelbooking.identity.application.usecase.impl;

import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.NOW;
import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.USER_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.team.hotelbooking.identity.application.command.UpdateUserStatusCommand;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.identity.domain.model.Role;
import com.team.hotelbooking.identity.domain.model.User;
import com.team.hotelbooking.identity.domain.repository.RefreshTokenRepository;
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
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@Tag("identity-status")
@DisplayName("Thay đổi trạng thái tài khoản bằng version hiện hành")
class UpdateUserStatusServiceTests {
  private static final UUID ADMIN_ID = UUID.fromString("1d000000-0000-4000-8000-000000000002");
  private static final Role ADMIN_ROLE = new Role(2, "ADMIN", "Quản trị", true);
  @Mock private UserRepository users;
  @Mock private RoleRepository roles;
  @Mock private UserRoleRepository userRoles;
  @Mock private RefreshTokenRepository refreshTokens;
  private UpdateUserStatusService service;

  @BeforeEach
  void setUp() {
    service =
        new UpdateUserStatusService(
            users, roles, userRoles, refreshTokens, Clock.fixed(NOW, ZoneOffset.UTC));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("validTransitions")
  @DisplayName("Chuyển trạng thái hợp lệ tăng authVersion, lưu người thực hiện và thu hồi phiên")
  void shouldInvalidateSessionsWhenStatusChanges(
      String scenario, User target, String requested, User.Status expected) {
    // Given
    givenAdministrator();
    given(users.findByIdForUpdate(USER_ID)).willReturn(Optional.of(target));
    given(users.updateStatus(any(User.class), eq(ADMIN_ID), eq("Khách yêu cầu")))
        .willAnswer(invocation -> invocation.getArgument(0));

    // When
    var result =
        service.execute(
            new UpdateUserStatusCommand(
                ADMIN_ID, USER_ID, requested, "  Khách yêu cầu  ", target.version()));

    // Then
    var saved = ArgumentCaptor.forClass(User.class);
    verify(users).updateStatus(saved.capture(), eq(ADMIN_ID), eq("Khách yêu cầu"));
    assertThat(saved.getValue().status()).isEqualTo(expected);
    assertThat(saved.getValue().authVersion()).isEqualTo(1L);
    assertThat(saved.getValue().updatedAt()).isEqualTo(NOW);
    assertThat(saved.getValue())
        .usingRecursiveComparison()
        .ignoringFields("status", "authVersion", "updatedAt")
        .isEqualTo(target);
    assertThat(result.id()).isEqualTo(USER_ID);
    assertThat(result.status()).isEqualTo(expected.name().toLowerCase(java.util.Locale.ROOT));
    verify(refreshTokens).revokeAllByUserId(USER_ID);
  }

  @Test
  @DisplayName("Yêu cầu cùng trạng thái không ghi lịch sử hoặc thu hồi phiên")
  void shouldPreserveSessionsWhenStatusIsUnchanged() {
    // Given
    givenAdministrator();
    given(users.findByIdForUpdate(USER_ID))
        .willReturn(Optional.of(IdentityTestFixtures.activeUser()));

    // When
    var result = service.execute(command("active", 0));

    // Then
    assertThat(result.status()).isEqualTo("active");
    verify(users, never()).updateStatus(any(), any(), any());
    verifyNoInteractions(refreshTokens, userRoles);
  }

  @Test
  @DisplayName("Version cũ không được ghi đè trạng thái, kể cả yêu cầu cùng trạng thái")
  void shouldRejectUpdateWhenExpectedVersionIsStale() {
    // Given
    givenAdministrator();
    given(users.findByIdForUpdate(USER_ID))
        .willReturn(Optional.of(IdentityTestFixtures.activeUser()));

    // When / Then
    assertFailure(command("active", 1), IdentityErrorCode.STALE_USER_VERSION);
    verifyNoStatusWrite();
  }

  @Test
  @DisplayName("Admin không thể tự thay đổi trạng thái tài khoản của mình")
  void shouldRejectUpdateWhenAdministratorTargetsOwnAccount() {
    // Given
    givenAdministrator();
    given(users.findByIdForUpdate(ADMIN_ID))
        .willReturn(
            Optional.of(IdentityTestFixtures.activeUser(ADMIN_ID, Set.of("ADMIN", "CUSTOMER"))));

    // When / Then
    assertFailure(
        new UpdateUserStatusCommand(ADMIN_ID, ADMIN_ID, "banned", null, 0),
        IdentityErrorCode.SELF_STATUS_CHANGE_FORBIDDEN);
    verifyNoStatusWrite();
  }

  @Test
  @DisplayName("Kết quả đếm chỉ còn một admin hoạt động phải chặn vô hiệu hóa tài khoản")
  void shouldRejectUpdateWhenOnlyOneActiveAdministratorIsReported() {
    // Given
    givenAdministrator();
    given(users.findByIdForUpdate(USER_ID))
        .willReturn(
            Optional.of(IdentityTestFixtures.activeUser(USER_ID, Set.of("ADMIN", "CUSTOMER"))));
    given(userRoles.countActiveUsersByRoleId(2)).willReturn(1L);

    // When / Then
    assertFailure(
        command("inactive", 0), IdentityErrorCode.LAST_ACTIVE_ADMIN_STATUS_CHANGE_FORBIDDEN);
    verifyNoStatusWrite();
  }

  @Test
  @DisplayName("Có admin hoạt động khác cho phép khóa một tài khoản ADMIN")
  void shouldAllowUpdateWhenAnotherActiveAdministratorRemains() {
    // Given
    givenAdministrator();
    given(users.findByIdForUpdate(USER_ID))
        .willReturn(
            Optional.of(IdentityTestFixtures.activeUser(USER_ID, Set.of("ADMIN", "CUSTOMER"))));
    given(userRoles.countActiveUsersByRoleId(2)).willReturn(2L);
    given(users.updateStatus(any(User.class), eq(ADMIN_ID), eq(null)))
        .willAnswer(invocation -> invocation.getArgument(0));

    // When
    var result = service.execute(command("banned", 0));

    // Then
    assertThat(result.status()).isEqualTo("banned");
    verify(refreshTokens).revokeAllByUserId(USER_ID);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidTransitions")
  @DisplayName("Chuyển trạng thái trái với trạng thái xác minh email không làm thay đổi tài khoản")
  void shouldRejectUpdateWhenEmailVerificationDoesNotAllowTransition(
      String scenario, User target, String requested) {
    // Given
    givenAdministrator();
    given(users.findByIdForUpdate(USER_ID)).willReturn(Optional.of(target));

    // When / Then
    assertFailure(command(requested, 0), IdentityErrorCode.INVALID_USER_STATUS_TRANSITION);
    verifyNoStatusWrite();
  }

  @Test
  @DisplayName("Người gọi không có quyền ADMIN không được đổi trạng thái tài khoản")
  void shouldRejectUpdateWhenActorIsNotAdministrator() {
    // Given
    given(roles.findByKeyForUpdate("ADMIN")).willReturn(Optional.of(ADMIN_ROLE));
    given(users.findById(ADMIN_ID))
        .willReturn(Optional.of(IdentityTestFixtures.activeUser(ADMIN_ID, Set.of("CUSTOMER"))));

    // When / Then
    assertFailure(command("banned", 0), IdentityErrorCode.ACCESS_DENIED);
    verifyNoStatusWrite();
  }

  @ParameterizedTest(name = "{0} → {1}")
  @CsvSource({"BANNED,ACCOUNT_LOCKED", "INACTIVE,ACCOUNT_LOCKED", "PENDING,EMAIL_NOT_VERIFIED"})
  @DisplayName("Admin bị khóa hoặc chưa xác minh không được đổi trạng thái tài khoản khác")
  void shouldRejectUpdateWhenAdministratorCannotLogIn(
      User.Status status, IdentityErrorCode expected) {
    // Given
    given(roles.findByKeyForUpdate("ADMIN")).willReturn(Optional.of(ADMIN_ROLE));
    User admin = IdentityTestFixtures.activeUser(ADMIN_ID, Set.of("ADMIN", "CUSTOMER"));
    given(users.findById(ADMIN_ID))
        .willReturn(Optional.of(IdentityTestFixtures.userWithStatus(admin, status)));

    // When / Then
    assertFailure(command("banned", 0), expected);
    verifyNoStatusWrite();
  }

  @ParameterizedTest(name = "Có bản ghi ADMIN nhưng bị vô hiệu hóa: {0}")
  @ValueSource(booleans = {false, true})
  @DisplayName("Vai trò ADMIN không khả dụng không cho phép thay đổi trạng thái")
  void shouldRejectUpdateWhenAdminRoleIsUnavailable(boolean disabled) {
    // Given
    given(roles.findByKeyForUpdate("ADMIN"))
        .willReturn(
            disabled ? Optional.of(new Role(2, "ADMIN", "Quản trị", false)) : Optional.empty());

    // When / Then
    assertFailure(command("banned", 0), IdentityErrorCode.ROLE_UNAVAILABLE);
    verifyNoInteractions(users, userRoles, refreshTokens);
  }

  @Test
  @DisplayName("Tài khoản đích không tồn tại không tạo lịch sử hoặc thu hồi token")
  void shouldRejectUpdateWhenTargetDoesNotExist() {
    // Given
    givenAdministrator();
    given(users.findByIdForUpdate(USER_ID)).willReturn(Optional.empty());

    // When / Then
    assertFailure(command("banned", 0), IdentityErrorCode.USER_NOT_FOUND);
    verifyNoStatusWrite();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidCommands")
  @DisplayName("Command đổi trạng thái không hợp lệ bị từ chối trước khi đọc DB")
  void shouldRejectUpdateWhenCommandIsInvalid(String scenario, UpdateUserStatusCommand command) {
    // When / Then
    assertFailure(command, IdentityErrorCode.VALIDATION_FAILED);
    verifyNoInteractions(users, roles, userRoles, refreshTokens);
  }

  private void givenAdministrator() {
    given(roles.findByKeyForUpdate("ADMIN")).willReturn(Optional.of(ADMIN_ROLE));
    given(users.findById(ADMIN_ID))
        .willReturn(
            Optional.of(IdentityTestFixtures.activeUser(ADMIN_ID, Set.of("ADMIN", "CUSTOMER"))));
  }

  private void verifyNoStatusWrite() {
    verify(users, never()).updateStatus(any(), any(), any());
    verifyNoInteractions(refreshTokens);
  }

  private void assertFailure(UpdateUserStatusCommand command, IdentityErrorCode expected) {
    assertThatThrownBy(() -> service.execute(command))
        .isInstanceOfSatisfying(
            IdentityException.class, error -> assertThat(error.code()).isEqualTo(expected));
  }

  private static UpdateUserStatusCommand command(String status, long version) {
    return new UpdateUserStatusCommand(ADMIN_ID, USER_ID, status, null, version);
  }

  private static Stream<Arguments> validTransitions() {
    return Stream.of(
        Arguments.of(
            "Khóa tài khoản đã xác minh",
            IdentityTestFixtures.activeUser(),
            " BANNED ",
            User.Status.BANNED),
        Arguments.of(
            "Mở khóa tài khoản đã xác minh",
            IdentityTestFixtures.userWithStatus(User.Status.BANNED),
            "active",
            User.Status.ACTIVE),
        Arguments.of(
            "Khóa tài khoản chưa xác minh",
            IdentityTestFixtures.userWithStatus(User.Status.PENDING),
            "banned",
            User.Status.BANNED),
        Arguments.of(
            "Mở khóa tài khoản chưa xác minh về pending",
            IdentityTestFixtures.userWithStatus(
                IdentityTestFixtures.userWithStatus(User.Status.PENDING), User.Status.BANNED),
            "pending",
            User.Status.PENDING));
  }

  private static Stream<Arguments> invalidTransitions() {
    return Stream.of(
        Arguments.of(
            "Chưa xác minh không được chuyển thẳng sang active",
            IdentityTestFixtures.userWithStatus(User.Status.PENDING),
            "active"),
        Arguments.of(
            "Đã xác minh không được chuyển về pending",
            IdentityTestFixtures.activeUser(),
            "pending"));
  }

  private static Stream<Arguments> invalidCommands() {
    return Stream.of(
        Arguments.of("Thiếu command", null),
        Arguments.of(
            "Thiếu người thực hiện", new UpdateUserStatusCommand(null, USER_ID, "banned", null, 0)),
        Arguments.of(
            "Thiếu tài khoản đích", new UpdateUserStatusCommand(ADMIN_ID, null, "banned", null, 0)),
        Arguments.of("Version âm", command("banned", -1)),
        Arguments.of(
            "Lý do vượt 500 ký tự",
            new UpdateUserStatusCommand(ADMIN_ID, USER_ID, "banned", "a".repeat(501), 0)),
        Arguments.of("Thiếu trạng thái", command(null, 0)),
        Arguments.of("Trạng thái trắng", command(" ", 0)),
        Arguments.of("Trạng thái không được hỗ trợ", command("deleted", 0)));
  }
}
