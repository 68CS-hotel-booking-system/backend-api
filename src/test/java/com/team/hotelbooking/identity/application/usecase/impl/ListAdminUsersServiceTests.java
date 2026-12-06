package com.team.hotelbooking.identity.application.usecase.impl;

import static com.team.hotelbooking.identity.application.usecase.impl.IdentityTestFixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.team.hotelbooking.identity.application.command.ListAdminUsersQuery;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.identity.domain.repository.UserRepository;
import com.team.hotelbooking.shared.pagination.PageQuery;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@Tag("identity-administration")
@DisplayName("Điều kiện lọc danh sách tài khoản quản trị")
class ListAdminUsersServiceTests {
  private static final UUID ADMIN_ID = UUID.fromString("1d000000-0000-4000-8000-000000000002");
  @Mock private UserRepository users;

  @ParameterizedTest(name = "Ngày kết thúc so với bắt đầu: {0} giây")
  @ValueSource(longs = {0, -1})
  @DisplayName("Khoảng thời gian rỗng hoặc ngược bị từ chối trước khi truy vấn danh sách")
  void shouldRejectSearchWhenCreatedDateRangeIsInvalid(long endOffset) {
    // Given
    given(users.findById(ADMIN_ID))
        .willReturn(
            Optional.of(IdentityTestFixtures.activeUser(ADMIN_ID, Set.of("ADMIN", "CUSTOMER"))));
    var query =
        new ListAdminUsersQuery(
            ADMIN_ID,
            null,
            null,
            null,
            NOW,
            NOW.plusSeconds(endOffset),
            null,
            new PageQuery(0, 10));
    var service = new ListAdminUsersService(users);

    // When / Then
    assertThatThrownBy(() -> service.execute(query))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.VALIDATION_FAILED));
    verify(users, never()).findAll(any(), any());
  }
}
