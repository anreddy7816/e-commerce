package com.foodstore.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.foodstore.common.util.Hashing;
import com.foodstore.notification.application.OutboxDispatcher;
import com.foodstore.notification.infra.LogEmailSender;
import com.foodstore.notification.infra.LogTextMessageSender;
import com.foodstore.order.application.PaymentTimeoutService;
import com.foodstore.payment.application.PaymentGateway.ProviderPayment;
import com.foodstore.payment.infra.MockPaymentGateway;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Catalogue, stock, delivery and helpers for order/payment tests. Ghee ₹450 (10 in stock), honey ₹300
 * (3 in stock), both GST 5%. Delivery zones from {@link CheckoutFixtures#setupDelivery()}.
 */
public abstract class OrderFixtures extends CheckoutFixtures {

    protected static final String GUEST_PHONE = "9876543210";

    @Autowired
    protected MockPaymentGateway gateway;
    @Autowired
    protected LogEmailSender emails;
    @Autowired
    protected LogTextMessageSender texts;
    @Autowired
    protected OutboxDispatcher dispatcher;
    @Autowired
    protected PaymentTimeoutService timeouts;

    protected String ghee;
    protected String honey;

    @BeforeEach
    void orderData() throws Exception {
        gateway.reset();
        emails.reset();
        texts.reset();
        setupDelivery();
        String cat = createCategory("Pantry", null).get("id").asText();
        ghee = variantId(publishedProduct(cat, "Ghee", "GHEE-500", "450"), 0);
        honey = variantId(publishedProduct(cat, "Honey", "HONEY-250", "300"), 0);
        LocalDate fresh = LocalDate.now().plusDays(300);
        receive(ghee, "G1", 10, fresh);
        receive(honey, "H1", 3, fresh);
    }

    // ------------------------------------------------------------------ stock

    /** Sellable units of a variant (same view the storefront uses). */
    protected int sellable(String variantId) {
        Integer n = jdbc.queryForObject("select coalesce(sum(qty_available), 0) from sellable_stock "
                + "where variant_id = ?::uuid", Integer.class, variantId);
        return n == null ? 0 : n;
    }

    protected int onHand(String variantId) {
        return jdbc.queryForObject("select coalesce(sum(qty_on_hand), 0) from inventory_batches where variant_id = ?::uuid",
                Integer.class, variantId);
    }

    protected int reserved(String variantId) {
        return jdbc.queryForObject("select coalesce(sum(qty_reserved), 0) from inventory_batches where variant_id = ?::uuid",
                Integer.class, variantId);
    }

    // ------------------------------------------------------------------ order access

    protected MvcResult getOrder(String orderId, String guestToken, Cookie... cookies) throws Exception {
        MockHttpServletRequestBuilder req = get("/api/v1/orders/" + orderId);
        if (guestToken != null) {
            req = req.header("X-Guest-Token", guestToken);
        }
        for (Cookie c : cookies) {
            req = req.cookie(c);
        }
        return mvc.perform(req).andReturn();
    }

    protected JsonNode order(String orderId, String guestToken) throws Exception {
        MvcResult r = getOrder(orderId, guestToken);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return body(r);
    }

    protected static String orderStatus(JsonNode order) {
        return order.get("statuses").get("status").asText();
    }

    protected static String paymentStatus(JsonNode order) {
        return order.get("statuses").get("paymentStatus").asText();
    }

    // ------------------------------------------------------------------ payments

    /** Online guest order (Hyderabad): 1 ghee = ₹450 + ₹40 delivery = ₹490; 2 or more ship free. */
    protected JsonNode onlineGuestOrder(int gheeQty) throws Exception {
        return placed(guestOrder(List.of(item(ghee, gheeQty)), "ONLINE", GUEST_PHONE));
    }

    protected MvcResult startPayment(String orderId, String guestToken) throws Exception {
        var req = postJson("/api/v1/payments/razorpay/order", Map.of("orderId", orderId));
        if (guestToken != null) {
            req = req.header("X-Guest-Token", guestToken);
        }
        return mvc.perform(req).andReturn();
    }

    /** Starts checkout and returns the provider order id. */
    protected String providerOrder(String orderId, String guestToken) throws Exception {
        MvcResult r = startPayment(orderId, guestToken);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return body(r).get("razorpayOrderId").asText();
    }

    protected static String checkoutSignature(String providerOrderId, String paymentId) {
        return Hashing.hmacSha256Hex(MockPaymentGateway.KEY_SECRET, providerOrderId + "|" + paymentId);
    }

    protected MvcResult verify(String orderId, String guestToken, String providerOrderId, String paymentId,
                               String signature) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("orderId", orderId);
        body.put("razorpayOrderId", providerOrderId);
        body.put("razorpayPaymentId", paymentId);
        body.put("razorpaySignature", signature);
        var req = postJson("/api/v1/payments/razorpay/verify", body);
        if (guestToken != null) {
            req = req.header("X-Guest-Token", guestToken);
        }
        return mvc.perform(req).andReturn();
    }

    /** A Razorpay-shaped webhook body for a payment event. */
    protected String webhookBody(String event, ProviderPayment p) throws Exception {
        Map<String, Object> entity = new HashMap<>();
        entity.put("id", p.id());
        entity.put("entity", "payment");
        entity.put("amount", p.amountPaise());
        entity.put("currency", p.currency());
        entity.put("status", p.status());
        entity.put("order_id", p.orderId());
        entity.put("method", p.method());
        entity.put("email", "someone@example.com");
        entity.put("contact", "+919876543210");
        entity.put("error_code", p.errorCode());
        entity.put("error_description", p.errorDescription());
        return toJson(Map.of("entity", "event", "account_id", "acc_test", "event", event,
                "contains", List.of("payment"), "payload", Map.of("payment", Map.of("entity", entity)),
                "created_at", 1764230400));
    }

    protected MvcResult sendWebhook(String body, String eventId, String signature) throws Exception {
        var req = post("/api/v1/webhooks/razorpay").contentType(MediaType.APPLICATION_JSON)
                .content(body.getBytes(StandardCharsets.UTF_8));
        if (eventId != null) {
            req = req.header("x-razorpay-event-id", eventId);
        }
        if (signature != null) {
            req = req.header("X-Razorpay-Signature", signature);
        }
        return mvc.perform(req).andReturn();
    }

    /** Sends a correctly signed webhook and returns the outcome (PROCESSED, DUPLICATE, …). */
    protected String webhook(String event, ProviderPayment p, String eventId) throws Exception {
        String body = webhookBody(event, p);
        MvcResult r = sendWebhook(body, eventId,
                Hashing.hmacSha256Hex(MockPaymentGateway.WEBHOOK_SECRET, body.getBytes(StandardCharsets.UTF_8)));
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return body(r).get("status").asText();
    }
}
