package com.team.hotelbooking.identity.application.result;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Tính an toàn null và bất biến của UserRolesResult")
class UserRolesResultTests {

  @Test
  @DisplayName("Chuyển danh sách roles null thành danh sách rỗng bất biến")
  void shouldConvertNullRolesToEmptyList() {
    // Given / When
    UserRolesResult result = new UserRolesResult(UUID.randomUUID(), null);

    // Then
    assertThat(result.roles()).isEmpty();
  }

  @Test
  @DisplayName("Sao chép phòng thủ danh sách roles")
  void shouldDefensivelyCopyRolesList() {
    // Given
    List<String> mutable = new ArrayList<>();
    mutable.add("CUSTOMER");

    // When
    UserRolesResult result = new UserRolesResult(UUID.randomUUID(), mutable);
    mutable.add("ADMIN");

    // Then
    assertThat(result.roles()).containsExactly("CUSTOMER");
    assertThatThrownBy(() -> result.roles().add("HOTEL_OWNER"))
        .isInstanceOf(UnsupportedOperationException.class);
  }
}
