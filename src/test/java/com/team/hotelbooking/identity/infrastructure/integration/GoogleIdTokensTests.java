package com.team.hotelbooking.identity.infrastructure.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.team.hotelbooking.identity.domain.exception.IdentityErrorCode;
import com.team.hotelbooking.identity.domain.exception.IdentityException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

@DisplayName("Xác minh Google ID token bằng chữ ký RSA cục bộ")
@Tag("UC-005")
class GoogleIdTokensTests {
  private static final Instant NOW = Instant.parse("2026-12-06T07:30:00Z");
  private static final String CLIENT_ID = "stayhub-test.apps.googleusercontent.com";
  private static final String NONCE = "browser-nonce";
  private static RSAKey signingKey;
  private static RSAKey unrelatedKey;
  private static GoogleIdTokens tokens;

  @BeforeAll
  static void setUpDecoder() throws JOSEException {
    signingKey = new RSAKeyGenerator(2048).generate();
    unrelatedKey = new RSAKeyGenerator(2048).generate();
    var decoder = NimbusJwtDecoder.withPublicKey(signingKey.toRSAPublicKey()).build();
    var timestampValidator = new JwtTimestampValidator();
    timestampValidator.setClock(Clock.fixed(NOW, ZoneOffset.UTC));
    decoder.setJwtValidator(timestampValidator);
    tokens = new GoogleIdTokens(CLIENT_ID, decoder);
  }

  @ParameterizedTest(name = "{0}, Workspace={1} → có thẩm quyền={2}")
  @MethodSource("verifiedEmails")
  @DisplayName("Chỉ Gmail và Google Workspace có quyền xác nhận địa chỉ email mới")
  void shouldClassifyEmailAuthorityWhenSignatureAndClaimsAreValid(
      String email, String hostedDomain, boolean authoritative) throws JOSEException {
    // Given
    var payload = claims().claim("email", email);
    if (hostedDomain != null) {
      payload.claim("hd", hostedDomain);
    }
    String credential = signed(payload.build(), signingKey);

    // When
    var account = tokens.verify(credential, NONCE);

    // Then
    assertThat(account.subject()).isEqualTo("google-subject");
    assertThat(account.email()).isEqualTo(email);
    assertThat(account.authoritativeEmail()).isEqualTo(authoritative);
  }

  @Test
  @DisplayName("Từ chối token có chữ ký của khóa khác")
  void shouldRejectTokenWhenSignatureIsInvalid() throws JOSEException {
    // Given
    String credential = signed(claims().build(), unrelatedKey);

    // When / Then
    assertInvalid(credential, NONCE);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidClaims")
  @DisplayName("Từ chối từng claim sai trong token đã ký hợp lệ")
  void shouldRejectTokenWhenARequiredClaimIsInvalid(
      String scenario, UnaryOperator<JWTClaimsSet.Builder> change) throws JOSEException {
    // Given
    String credential = signed(change.apply(claims()).build(), signingKey);

    // When / Then
    assertInvalid(credential, NONCE);
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"another-browser"})
  @DisplayName("Từ chối token khi trình duyệt không cung cấp đúng nonce")
  void shouldRejectTokenWhenBrowserNonceDoesNotMatch(String nonce) throws JOSEException {
    // Given
    String credential = signed(claims().build(), signingKey);

    // When / Then
    assertInvalid(credential, nonce);
  }

  private static Stream<Arguments> verifiedEmails() {
    return Stream.of(
        Arguments.of("guest@gmail.com", null, true),
        Arguments.of("guest@example.com", null, false),
        Arguments.of("guest@example.com", "example.com", true));
  }

  private static Stream<Arguments> invalidClaims() {
    return Stream.of(
        invalid("Sai ứng dụng nhận token", builder -> builder.audience("another-client")),
        invalid("Sai nhà phát hành", builder -> builder.issuer("https://example.com")),
        invalid(
            "Hết hạn quá thời gian dung sai",
            builder -> builder.expirationTime(Date.from(NOW.minusSeconds(120)))),
        invalid("Email chưa được xác minh", builder -> builder.claim("email_verified", false)));
  }

  private static Arguments invalid(String scenario, UnaryOperator<JWTClaimsSet.Builder> change) {
    return Arguments.of(scenario, change);
  }

  private static JWTClaimsSet.Builder claims() {
    return new JWTClaimsSet.Builder()
        .issuer("https://accounts.google.com")
        .audience(CLIENT_ID)
        .subject("google-subject")
        .expirationTime(Date.from(NOW.plusSeconds(300)))
        .claim("email", "guest@gmail.com")
        .claim("email_verified", true)
        .claim("nonce", NONCE);
  }

  private static String signed(JWTClaimsSet claims, RSAKey key) throws JOSEException {
    SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
    jwt.sign(new RSASSASigner(key));
    return jwt.serialize();
  }

  private static void assertInvalid(String credential, String nonce) {
    assertThatThrownBy(() -> tokens.verify(credential, nonce))
        .isInstanceOfSatisfying(
            IdentityException.class,
            error -> assertThat(error.code()).isEqualTo(IdentityErrorCode.GOOGLE_TOKEN_INVALID));
  }
}
