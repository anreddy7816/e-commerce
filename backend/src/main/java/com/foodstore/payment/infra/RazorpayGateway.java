package com.foodstore.payment.infra;

import com.fasterxml.jackson.databind.JsonNode;
import com.foodstore.payment.application.PaymentGateway;
import com.foodstore.payment.application.PaymentProperties;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Razorpay REST adapter (Orders and Payments APIs, HTTP Basic auth with key id/secret). Formats checked
 * against Razorpay's documentation on 2026-11-27; exercised against a local fake server in tests. It has
 * not yet been run against Razorpay test mode (no test keys available).
 */
@Component
@ConditionalOnProperty(prefix = "app.payments", name = "provider", havingValue = "razorpay")
public class RazorpayGateway implements PaymentGateway {

    private final PaymentProperties props;
    private final RestClient http;

    public RazorpayGateway(PaymentProperties props) {
        if (blank(props.keyId()) || blank(props.keySecret()) || blank(props.webhookSecret())) {
            throw new IllegalStateException(
                    "Razorpay is selected but RAZORPAY_KEY_ID / RAZORPAY_KEY_SECRET / RAZORPAY_WEBHOOK_SECRET are not set");
        }
        this.props = props;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(props.connectTimeout());
        factory.setReadTimeout(props.readTimeout());
        this.http = RestClient.builder()
                .baseUrl(props.baseUrl())
                .requestFactory(factory)
                .defaultHeaders(h -> h.setBasicAuth(props.keyId(), props.keySecret()))
                .build();
    }

    @Override
    public String provider() {
        return "RAZORPAY";
    }

    @Override
    public String keyId() {
        return props.keyId();
    }

    @Override
    public String keySecret() {
        return props.keySecret();
    }

    @Override
    public String webhookSecret() {
        return props.webhookSecret();
    }

    @Override
    public ProviderOrder createOrder(long amountPaise, String currency, String receipt, Map<String, String> notes) {
        Map<String, Object> body = new HashMap<>();
        body.put("amount", amountPaise);
        body.put("currency", currency);
        body.put("receipt", receipt);
        body.put("notes", notes);
        JsonNode r = call(() -> http.post().uri("/v1/orders").contentType(MediaType.APPLICATION_JSON).body(body)
                .retrieve().body(JsonNode.class));
        return new ProviderOrder(r.path("id").asText(), r.path("amount").asLong(), r.path("currency").asText(),
                r.path("status").asText());
    }

    @Override
    public ProviderPayment fetchPayment(String paymentId) {
        return ProviderPayment.fromJson(call(() -> http.get().uri("/v1/payments/{id}", paymentId)
                .retrieve().body(JsonNode.class)));
    }

    @Override
    public List<ProviderPayment> fetchOrderPayments(String providerOrderId) {
        JsonNode r = call(() -> http.get().uri("/v1/orders/{id}/payments", providerOrderId)
                .retrieve().body(JsonNode.class));
        List<ProviderPayment> result = new ArrayList<>();
        r.path("items").forEach(p -> result.add(ProviderPayment.fromJson(p)));
        return result;
    }

    private static JsonNode call(java.util.function.Supplier<JsonNode> request) {
        try {
            JsonNode body = request.get();
            if (body == null) {
                throw new PaymentProviderException("Empty response from Razorpay");
            }
            return body;
        } catch (RestClientResponseException e) {
            String description = "";
            try {
                JsonNode err = e.getResponseBodyAs(JsonNode.class);
                description = err == null ? "" : err.path("error").path("description").asText("");
            } catch (RuntimeException ignored) {
                // body wasn't JSON
            }
            throw new PaymentProviderException("Razorpay returned " + e.getStatusCode().value()
                    + (description.isEmpty() ? "" : ": " + description), e);
        } catch (ResourceAccessException e) {
            throw new PaymentProviderException("Razorpay unreachable: " + e.getMessage(), e);
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
