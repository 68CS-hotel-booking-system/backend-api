package com.team.hotelbooking.identity.api.dto.request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.team.hotelbooking.identity.api.controller.GoogleAuthController.GoogleChallenge;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Bảo vệ dữ liệu nhạy cảm và danh sách bất biến ở Identity API DTO")
class IdentityRequestHardeningTests {

  @Test
  @DisplayName("GoogleChallenge che nonce trong toString")
  void shouldRedactNonceInGoogleChallengeToString() {
    // Given / When
    GoogleChallenge challenge = new GoogleChallenge("client-123", "secret-nonce-xyz");

    // Then
    assertThat(challenge.toString()).doesNotContain("secret-nonce-xyz");
    assertThat(challenge.toString()).contains("REDACTED");
  }

  @Test
  @DisplayName("CreateAdminUserRequest sao chép phòng thủ danh sách roles")
  void shouldDefensivelyCopyRolesInCreateAdminUserRequest() {
    // Given
    List<String> mutableRoles = new ArrayList<>();
    mutableRoles.add("HOTEL_OWNER");

    // When
    CreateAdminUserRequest request =
        new CreateAdminUserRequest(
            "  Nguyễn Văn A  ", "  Owner@Test.VN ", " 0901234567 ", mutableRoles);
    mutableRoles.clear();

    // Then
    assertThat(request.fullName()).isEqualTo("Nguyễn Văn A");
    assertThat(request.email()).isEqualTo("owner@test.vn");
    assertThat(request.roles()).containsExactly("HOTEL_OWNER");
    assertThatThrownBy(() -> request.roles().add("ADMIN"))
        .isInstanceOf(UnsupportedOperationException.class);
  }
}
