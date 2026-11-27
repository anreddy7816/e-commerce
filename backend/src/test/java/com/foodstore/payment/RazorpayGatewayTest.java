package com.foodstore.payment;

import com.foodstore.payment.application.PaymentGateway.PaymentProviderException;
import com.foodstore.payment.application.PaymentGateway.ProviderOrder;
import com.foodstore.payment.application.PaymentGateway.ProviderPayment;
import com.foodstore.payment.application.PaymentProperties;
import com.foodstore.payment.infra.RazorpayGateway;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The Razorpay adapter against a local fake of the Razorpay REST API (request shapes and responses as in
 * Razorpay's docs). Proves auth, paths, JSON mapping and error handling; not a substitute for a test-mode run.
 */
class RazorpayGatewayTest {

    private HttpServer server;
    private RazorpayGateway gateway;
    private final Map<String, String> lastRequest = new ConcurrentHashMap<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/orders", exchange -> {
            lastRequest.put("auth", String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            lastRequest.put("method", exchange.getRequestMethod());
            lastRequest.put("path", exchange.getRequestURI().getPath());
            lastRequest.put("body", new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String path = exchange.getRequestURI().getPath();
            String response;
            int status = 200;
            if (path.endsWith("/payments")) {
                response = """
                        {"entity":"collection","count":2,"items":[
                          {"id":"pay_1","entity":"payment","amount":49000,"currency":"INR","status":"failed",
                           "order_id":"order_abc","method":"upi","captured":false,"error_code":"BAD_REQUEST_ERROR",
                           "error_description":"Payment failed"},
                          {"id":"pay_2","entity":"payment","amount":49000,"currency":"INR","status":"captured",
                           "order_id":"order_abc","method":"card","captured":true,"card":{"last4":"1111"}}]}
                        """;
            } else if (exchange.getRequestBody() != null && lastRequest.get("body").contains("\"amount\":5")) {
                status = 400;
                response = """
                        {"error":{"code":"BAD_REQUEST_ERROR","description":"Order amount less than minimum amount allowed",
                        "source":"business","step":"payment_initiation","reason":"input_validation_failed","metadata":{}}}
                        """;
            } else {
                response = """
                        {"id":"order_abc","entity":"order","amount":49000,"amount_paid":0,"amount_due":49000,
                         "currency":"INR","receipt":"FS-2026-001001-x","status":"created","attempts":0,
                         "notes":{"order_id":"o1"},"created_at":1764230400}
                        """;
            }
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.createContext("/v1/payments/", exchange -> {
            byte[] bytes = """
                    {"id":"pay_2","entity":"payment","amount":49000,"currency":"INR","status":"captured",
                     "order_id":"order_abc","method":"upi","captured":true,"vpa":"someone@upi"}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        gateway = new RazorpayGateway(new PaymentProperties("razorpay", "rzp_test_key", "secret_value", "whsec",
                "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofSeconds(2), Duration.ofSeconds(2)));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void createsOrdersWithBasicAuthAndAmountInPaise() {
        ProviderOrder o = gateway.createOrder(49000, "INR", "FS-2026-001001-x", Map.of("order_id", "o1"));
        assertThat(o.id()).isEqualTo("order_abc");
        assertThat(o.amountPaise()).isEqualTo(49000);
        assertThat(o.status()).isEqualTo("created");
        assertThat(lastRequest.get("method")).isEqualTo("POST");
        assertThat(lastRequest.get("auth")).isEqualTo("Basic "
                + Base64.getEncoder().encodeToString("rzp_test_key:secret_value".getBytes(StandardCharsets.UTF_8)));
        assertThat(lastRequest.get("body")).contains("\"amount\":49000").contains("\"currency\":\"INR\"")
                .contains("\"receipt\":\"FS-2026-001001-x\"").contains("\"order_id\":\"o1\"");
    }

    @Test
    void fetchesPaymentsAndAnOrdersAttempts() {
        ProviderPayment p = gateway.fetchPayment("pay_2");
        assertThat(p.status()).isEqualTo("captured");
        assertThat(p.orderId()).isEqualTo("order_abc");
        assertThat(p.amountPaise()).isEqualTo(49000);

        List<ProviderPayment> attempts = gateway.fetchOrderPayments("order_abc");
        assertThat(attempts).extracting(ProviderPayment::status).containsExactly("failed", "captured");
        assertThat(attempts.get(0).errorDescription()).isEqualTo("Payment failed");
        assertThat(lastRequest.get("path")).isEqualTo("/v1/orders/order_abc/payments");
    }

    @Test
    void providerErrorsBecomeProviderExceptionsWithTheirDescription() {
        assertThatThrownBy(() -> gateway.createOrder(5, "INR", "r", Map.of()))
                .isInstanceOf(PaymentProviderException.class)
                .hasMessageContaining("400").hasMessageContaining("minimum amount");
    }

    @Test
    void unreachableProviderIsAProviderException() {
        server.stop(0);
        assertThatThrownBy(() -> gateway.fetchPayment("pay_2")).isInstanceOf(PaymentProviderException.class)
                .hasMessageContaining("unreachable");
    }

    @Test
    void refusesToStartWithoutKeys() {
        assertThatThrownBy(() -> new RazorpayGateway(new PaymentProperties("razorpay", "", "", "", null, null, null)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("RAZORPAY_KEY_ID");
    }
}
