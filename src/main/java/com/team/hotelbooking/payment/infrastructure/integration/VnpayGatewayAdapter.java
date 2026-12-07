package com.team.hotelbooking.payment.infrastructure.integration;

import com.team.hotelbooking.payment.application.port.VnpayGateway;
import com.team.hotelbooking.payment.domain.exception.FinanceErrorCode;
import com.team.hotelbooking.payment.domain.exception.FinanceException;
import com.team.hotelbooking.payment.infrastructure.config.VnpayProperties;
import com.team.hotelbooking.shared.time.BusinessTime;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class VnpayGatewayAdapter implements VnpayGateway {
  private static final DateTimeFormatter DATE =
      DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(BusinessTime.ZONE);
  private final VnpayProperties properties;
  private final HttpClient http;
  private final JsonMapper json = JsonMapper.builder().build();

  @Autowired
  public VnpayGatewayAdapter(VnpayProperties properties) {
    this(properties, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
  }

  VnpayGatewayAdapter(VnpayProperties properties, HttpClient http) {
    this.properties = properties;
    this.http = http;
  }

  @Override
  public boolean enabled() {
    return properties.enabled();
  }

  @Override
  public boolean matchesMerchant(String tmnCode) {
    return enabled() && properties.tmnCode().equals(tmnCode);
  }

  @Override
  public String createUrl(
      UUID paymentId,
      long amountVnd,
      String bookingCode,
      Instant createdAt,
      Instant expiresAt,
      String ipAddress) {
    return signedUrl("pay", paymentId, amountVnd, bookingCode, createdAt, expiresAt, ipAddress);
  }

  @Override
  public String createQr(
      UUID paymentId,
      long amountVnd,
      String bookingCode,
      Instant createdAt,
      Instant expiresAt,
      String ipAddress) {
    var uri =
        URI.create(
            signedUrl("genqr", paymentId, amountVnd, bookingCode, createdAt, expiresAt, ipAddress));
    var request =
        HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(5))
            .header("Accept", "application/json")
            .GET()
            .build();
    try {
      var response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (response.statusCode() != 200
          || response.body() == null
          || response.body().length() > 16384) {
        throw new FinanceException(FinanceErrorCode.PAYMENT_QR_UNAVAILABLE);
      }
      var body = json.readTree(response.body());
      var content = body.path("qrcontent");
      if (!"00".equals(body.path("code").asText())
          || !content.isString()
          || content.asText().isBlank()
          || content.asText().length() > 2048) {
        throw new FinanceException(FinanceErrorCode.PAYMENT_QR_UNAVAILABLE);
      }
      return content.asText();
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      throw new FinanceException(FinanceErrorCode.PAYMENT_QR_UNAVAILABLE);
    } catch (IOException | tools.jackson.core.JacksonException exception) {
      throw new FinanceException(FinanceErrorCode.PAYMENT_QR_UNAVAILABLE);
    }
  }

  private String signedUrl(
      String command,
      UUID paymentId,
      long amountVnd,
      String bookingCode,
      Instant createdAt,
      Instant expiresAt,
      String ipAddress) {
    if (!enabled()) throw new IllegalStateException("VNPAY chưa được bật.");
    Map<String, String> parameters = new TreeMap<>();
    parameters.put("vnp_Version", "2.1.0");
    parameters.put("vnp_Command", command);
    parameters.put("vnp_TmnCode", properties.tmnCode());
    parameters.put("vnp_Amount", Long.toString(Math.multiplyExact(amountVnd, 100)));
    parameters.put("vnp_CurrCode", "VND");
    parameters.put("vnp_TxnRef", paymentId.toString());
    parameters.put("vnp_OrderInfo", "Thanh toan dat phong " + bookingCode);
    parameters.put("vnp_OrderType", "other");
    parameters.put("vnp_Locale", "vn");
    parameters.put("vnp_ReturnUrl", properties.returnUrl());
    parameters.put("vnp_IpAddr", ipAddress);
    parameters.put("vnp_CreateDate", DATE.format(createdAt));
    parameters.put("vnp_ExpireDate", DATE.format(expiresAt));
    String query = canonical(parameters);
    return properties.paymentUrl()
        + "?"
        + query
        + "&vnp_SecureHash="
        + HexFormat.of().formatHex(hmac(query));
  }

  @Override
  public VnpayRefundResponse refund(VnpayRefundRequest req) {
    if (!enabled()) {
      throw new FinanceException(FinanceErrorCode.PAYMENT_UNAVAILABLE);
    }
    if (req == null
        || req.paymentId() == null
        || req.refundAmountVnd() <= 0
        || req.originalPaidAt() == null) {
      throw new FinanceException(FinanceErrorCode.INVALID_REFUND);
    }
    String requestId = UUID.randomUUID().toString().replace("-", "");
    String version = "2.1.0";
    String command = "refund";
    String tmnCode = properties.tmnCode();
    String txnType = req.partial() ? "03" : "02";
    String txnRef = req.paymentId().toString();
    String amount = Long.toString(Math.multiplyExact(req.refundAmountVnd(), 100));
    String txnNo = req.originalTransactionNo() == null ? "" : req.originalTransactionNo().trim();
    String txnDate = DATE.format(req.originalPaidAt());
    String createBy =
        req.createdBy() == null || req.createdBy().isBlank() ? "admin" : req.createdBy().trim();
    String createDate = DATE.format(req.requestedAt());
    String ipAddr =
        req.ipAddress() == null || req.ipAddress().isBlank() ? "127.0.0.1" : req.ipAddress().trim();
    String orderInfo =
        req.orderInfo() == null || req.orderInfo().isBlank()
            ? "Hoan tien dat phong"
            : req.orderInfo().trim();

    String checksumData =
        refundChecksumData(
            requestId,
            version,
            command,
            tmnCode,
            txnType,
            txnRef,
            amount,
            txnNo,
            txnDate,
            createBy,
            createDate,
            ipAddr,
            orderInfo);
    String secureHash = HexFormat.of().formatHex(hmac(checksumData));

    Map<String, String> payload = new java.util.LinkedHashMap<>();
    payload.put("vnp_RequestId", requestId);
    payload.put("vnp_Version", version);
    payload.put("vnp_Command", command);
    payload.put("vnp_TmnCode", tmnCode);
    payload.put("vnp_TransactionType", txnType);
    payload.put("vnp_TxnRef", txnRef);
    payload.put("vnp_Amount", amount);
    payload.put("vnp_TransactionNo", txnNo);
    payload.put("vnp_TransactionDate", txnDate);
    payload.put("vnp_CreateBy", createBy);
    payload.put("vnp_CreateDate", createDate);
    payload.put("vnp_IpAddr", ipAddr);
    payload.put("vnp_OrderInfo", orderInfo);
    payload.put("vnp_SecureHash", secureHash);

    String jsonBody = json.writeValueAsString(payload);
    var request =
        HttpRequest.newBuilder(URI.create(properties.apiUrl()))
            .timeout(Duration.ofSeconds(10))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
            .build();
    try {
      var response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (response.statusCode() != 200 || response.body() == null || response.body().isBlank()) {
        throw new FinanceException(
            FinanceErrorCode.REFUND_GATEWAY_ERROR,
            "Cổng hoàn tiền VNPAY trả về HTTP " + response.statusCode() + ".");
      }
      var tree = json.readTree(response.body());
      String responseCode = tree.path("vnp_ResponseCode").asText("");
      String message = tree.path("vnp_Message").asText("Không rõ phản hồi từ VNPAY.");
      String refundTxnNo = tree.path("vnp_TransactionNo").asText("");
      boolean ok = "00".equals(responseCode);
      if (!ok) {
        return new VnpayRefundResponse(false, responseCode, message, refundTxnNo);
      }
      String ref =
          !refundTxnNo.isBlank() && !"0".equals(refundTxnNo)
              ? refundTxnNo
              : "VNPAY-" + requestId.substring(0, 12);
      return new VnpayRefundResponse(true, responseCode, message, ref);
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      throw new FinanceException(FinanceErrorCode.REFUND_GATEWAY_ERROR);
    } catch (IOException | tools.jackson.core.JacksonException exception) {
      throw new FinanceException(FinanceErrorCode.REFUND_GATEWAY_ERROR);
    }
  }

  static String refundChecksumData(
      String requestId,
      String version,
      String command,
      String tmnCode,
      String txnType,
      String txnRef,
      String amount,
      String txnNo,
      String txnDate,
      String createBy,
      String createDate,
      String ipAddr,
      String orderInfo) {
    return String.join(
        "|",
        requestId,
        version,
        command,
        tmnCode,
        txnType,
        txnRef,
        amount,
        txnNo,
        txnDate,
        createBy,
        createDate,
        ipAddr,
        orderInfo);
  }

  @Override
  public boolean verify(Map<String, String> parameters) {
    String signature = parameters.get("vnp_SecureHash");
    if (!enabled() || signature == null || !signature.matches("[a-fA-F0-9]{128}")) return false;
    return MessageDigest.isEqual(hmac(canonical(parameters)), HexFormat.of().parseHex(signature));
  }

  private byte[] hmac(String query) {
    try {
      Mac mac = Mac.getInstance("HmacSHA512");
      mac.init(
          new SecretKeySpec(
              properties.hashSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
      return mac.doFinal(query.getBytes(StandardCharsets.UTF_8));
    } catch (GeneralSecurityException exception) {
      throw new IllegalStateException("Không thể ký yêu cầu VNPAY.", exception);
    }
  }

  private static String canonical(Map<String, String> parameters) {
    return new TreeMap<>(parameters)
        .entrySet().stream()
            .filter(
                e ->
                    e.getKey().startsWith("vnp_")
                        && !e.getKey().equals("vnp_SecureHash")
                        && !e.getKey().equals("vnp_SecureHashType"))
            .filter(e -> e.getValue() != null && !e.getValue().isEmpty())
            .map(
                e ->
                    URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)
                        + "="
                        + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
            .collect(Collectors.joining("&"));
  }
}
