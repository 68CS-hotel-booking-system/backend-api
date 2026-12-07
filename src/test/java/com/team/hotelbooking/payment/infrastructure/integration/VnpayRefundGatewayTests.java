package com.team.hotelbooking.payment.infrastructure.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.team.hotelbooking.payment.application.port.VnpayGateway;
import com.team.hotelbooking.payment.domain.exception.FinanceErrorCode;
import com.team.hotelbooking.payment.domain.exception.FinanceException;
import com.team.hotelbooking.payment.infrastructure.config.VnpayProperties;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class VnpayRefundGatewayTests {

  private static VnpayProperties props() {
    return new VnpayProperties(
        true,
        "TESTCODE",
        "sandbox-test-secret",
        "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html",
        "http://localhost:5173/payment/return",
        "https://sandbox.vnpayment.vn/merchant_webapi/api/transaction");
  }

  @Test
  @SuppressWarnings("unchecked")
  void shouldSendPartialRefund03AndParseVnpaySuccess() throws Exception {
    HttpClient http = mock(HttpClient.class);
    HttpResponse<String> response = mock(HttpResponse.class);
    given(response.statusCode()).willReturn(200);
    given(response.body())
        .willReturn(
            "{\"vnp_ResponseCode\":\"00\",\"vnp_Message\":\"Refund Success\",\"vnp_TransactionNo\":\"14998877\"}");
    given(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
        .willReturn(response);

    VnpayGatewayAdapter adapter = new VnpayGatewayAdapter(props(), http);
    var result =
        adapter.refund(
            new VnpayGateway.VnpayRefundRequest(
                UUID.fromString("11111111-1111-4111-8111-111111111111"),
                500_000L,
                true,
                "14990001",
                Instant.parse("2026-12-01T10:00:00Z"),
                "admin-id",
                Instant.parse("2026-12-01T11:00:00Z"),
                "127.0.0.1",
                "Hoan tien don BK-001"));

    assertThat(result.success()).isTrue();
    assertThat(result.responseCode()).isEqualTo("00");
    assertThat(result.transactionNo()).isEqualTo("14998877");

    ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
    verify(http).send(captor.capture(), any());
    assertThat(captor.getValue().uri().toString())
        .isEqualTo("https://sandbox.vnpayment.vn/merchant_webapi/api/transaction");
  }

  @Test
  @SuppressWarnings("unchecked")
  void shouldReturnFailureDetailsWhenVnpayDeclinesOrNetworkErrors() throws Exception {
    HttpClient http = mock(HttpClient.class);
    HttpResponse<String> declined = mock(HttpResponse.class);
    given(declined.statusCode()).willReturn(200);
    given(declined.body())
        .willReturn("{\"vnp_ResponseCode\":\"94\",\"vnp_Message\":\"Duplicate request\"}");
    given(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
        .willReturn(declined);

    VnpayGatewayAdapter adapter = new VnpayGatewayAdapter(props(), http);
    var req =
        new VnpayGateway.VnpayRefundRequest(
            UUID.randomUUID(),
            1_000_000L,
            false,
            "14990002",
            Instant.parse("2026-12-01T10:00:00Z"),
            "admin-id",
            Instant.parse("2026-12-01T11:00:00Z"),
            "127.0.0.1",
            "Hoan tien don BK-002");

    var result = adapter.refund(req);
    assertThat(result.success()).isFalse();
    assertThat(result.responseCode()).isEqualTo("94");

    given(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
        .willThrow(new IOException("timeout"));
    assertThatThrownBy(() -> adapter.refund(req))
        .isInstanceOf(FinanceException.class)
        .extracting(e -> ((FinanceException) e).code())
        .isEqualTo(FinanceErrorCode.REFUND_GATEWAY_ERROR);
  }
}
