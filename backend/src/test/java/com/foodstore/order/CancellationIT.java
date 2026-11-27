package com.foodstore.order;

import com.fasterxml.jackson.databind.JsonNode;
import com.foodstore.common.security.RoleCode;
import com.foodstore.support.OrderFixtures;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class CancellationIT extends OrderFixtures {

    private MvcResult cancel(String orderId, String token, String reason) throws Exception {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("reason", reason);
        var req = postJson("/api/v1/orders/" + orderId + "/cancel", body);
        if (token != null) {
            req = req.header("X-Guest-Token", token);
        }
        return mvc.perform(req).andReturn();
    }

    @Test
    void cancellingACodOrderReturnsStockToItsBatchAndReleasesTheCoupon() throws Exception {
        createCoupon(coupon("SAVE20", "FLAT", "20"));
        Map<String, Object> body = guestOrder(List.of(item(ghee, 3)), "COD", GUEST_PHONE);
        body.put("couponCode", "SAVE20");
        JsonNode placed = placed(body);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        assertThat(onHand(ghee)).isEqualTo(7);

        MvcResult r = cancel(orderId, token, "Ordered by mistake");
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        JsonNode order = body(r);
        assertThat(orderStatus(order)).isEqualTo("CANCELLED");
        assertThat(order.get("statuses").get("codStatus").asText()).isEqualTo("NOT_COLLECTED");
        assertThat(order.get("cancellation").get("reason").asText()).isEqualTo("CUSTOMER_REQUEST");
        assertThat(order.get("cancellation").get("note").asText()).isEqualTo("Ordered by mistake");
        assertThat(order.get("canCancel").asBoolean()).isFalse();
        assertThat(order.get("refunds")).isEmpty();

        assertThat(onHand(ghee)).isEqualTo(10);
        assertThat(sellable(ghee)).isEqualTo(10);
        assertThat(jdbc.queryForList("select type from inventory_movements where reference_type = 'ORDER' "
                + "and variant_id = ?::uuid", String.class, ghee)).contains("RETURN");
        assertThat(jdbc.queryForObject("select used_count from coupons", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select status from coupon_redemptions", String.class)).isEqualTo("RELEASED");

        // cancelled once is enough
        MvcResult again = cancel(orderId, token, null);
        assertThat(again.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(again).get("code").asText()).isEqualTo("ORDER_NOT_CANCELLABLE");

        dispatcher.dispatchDue();
        assertThat(emails.sent()).extracting(m -> m.subject()).anyMatch(s -> s.contains("cancelled"));
    }

    @Test
    void cancellingAnUnpaidOnlineOrderReleasesTheReservation() throws Exception {
        JsonNode placed = onlineGuestOrder(2);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        assertThat(reserved(ghee)).isEqualTo(2);

        assertThat(cancel(orderId, token, null).getResponse().getStatus()).isEqualTo(200);
        assertThat(reserved(ghee)).isZero();
        assertThat(onHand(ghee)).isEqualTo(10);
        assertThat(jdbc.queryForList("select status from stock_reservations", String.class)).containsOnly("RELEASED");
        // the held confirmation will never be sent
        assertThat(jdbc.queryForObject("select count(*) from notification_outbox where template = 'ORDER_CONFIRMED'",
                Integer.class)).isZero();
    }

    @Test
    void paymentArrivingAfterTheCustomerCancelledIsRefunded() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        String providerOrder = providerOrder(orderId, token);
        cancel(orderId, token, null);

        webhook("payment.captured", gateway.simulatePayment(providerOrder, "captured", null), "evt_after_cancel");
        JsonNode order = order(orderId, token);
        assertThat(orderStatus(order)).isEqualTo("CANCELLED");
        assertThat(order.get("refunds").get(0).get("type").asText()).isEqualTo("LATE_PAYMENT");
        assertThat(onHand(ghee)).isEqualTo(10);
    }

    @Test
    void cancellingAPaidOrderCreatesARefundThatAnAdminCompletes() throws Exception {
        JsonNode placed = onlineGuestOrder(1);
        String orderId = placed.get("orderId").asText();
        String token = placed.get("guestAccessToken").asText();
        webhook("payment.captured", gateway.simulatePayment(providerOrder(orderId, token), "captured", null), "evt_1");
        assertThat(onHand(ghee)).isEqualTo(9);

        JsonNode order = body(cancel(orderId, token, "Changed my mind"));
        assertThat(orderStatus(order)).isEqualTo("CANCELLED");
        assertThat(paymentStatus(order)).isEqualTo("PAID");
        assertThat(order.get("refunds")).hasSize(1);
        JsonNode refund = order.get("refunds").get(0);
        assertThat(refund.get("type").asText()).isEqualTo("CANCELLATION");
        assertThat(refund.get("status").asText()).isEqualTo("APPROVED");
        assertThat(refund.get("amount").asText()).isEqualTo("490.00");
        assertThat(refund.get("refundNumber").asText()).matches("RF-\\d{4}-\\d{6}");
        assertThat(onHand(ghee)).isEqualTo(10);
        dispatcher.dispatchDue();
        assertThat(emails.sent()).anyMatch(m -> m.body().contains("A refund of ₹490.00 has been started"));

        Cookie refundsAdmin = staffSession("orders@example.com", RoleCode.ORDER_MANAGER);
        JsonNode list = body(mvc.perform(get("/api/v1/admin/refunds?status=APPROVED").cookie(refundsAdmin)).andReturn());
        assertThat(list.get("items")).hasSize(1);
        MvcResult done = mvc.perform(postJson("/api/v1/admin/refunds/" + refund.get("id").asText() + "/mark-completed",
                Map.of("reference", "UPI-REF-123")).cookie(refundsAdmin)).andReturn();
        assertThat(done.getResponse().getStatus()).as(done.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(body(done).get("status").asText()).isEqualTo("COMPLETED");

        JsonNode after = order(orderId, token);
        assertThat(paymentStatus(after)).isEqualTo("REFUNDED");
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action = 'REFUND_COMPLETED'",
                Integer.class)).isEqualTo(1);
        // completing twice is not allowed
        assertThat(mvc.perform(postJson("/api/v1/admin/refunds/" + refund.get("id").asText() + "/mark-completed",
                Map.of("reference", "again")).cookie(refundsAdmin)).andReturn().getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void adminsCancelWithAReasonAndTheChangeIsAudited() throws Exception {
        JsonNode placed = placed(guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE));
        String orderId = placed.get("orderId").asText();
        Cookie manager = staffSession("manager@example.com", RoleCode.ORDER_MANAGER);

        MvcResult r = mvc.perform(postJson("/api/v1/admin/orders/" + orderId + "/cancel",
                Map.of("reason", "OUT_OF_STOCK", "note", "Jar broken in storage")).cookie(manager)).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        JsonNode detail = body(r);
        assertThat(detail.get("order").get("statuses").get("status").asText()).isEqualTo("CANCELLED");
        assertThat(detail.get("order").get("cancellation").get("cancelledBy").asText()).isEqualTo("ADMIN");
        assertThat(detail.get("guest").asBoolean()).isTrue();
        assertThat(detail.get("reservations").get(0).get("status").asText()).isEqualTo("RETURNED");
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action = 'ORDER_CANCELLED' "
                + "and entity_id = ?", Integer.class, orderId)).isEqualTo(1);
        assertThat(onHand(ghee)).isEqualTo(10);
    }

    @Test
    void adminOrderEndpointsEnforcePermissions() throws Exception {
        JsonNode placed = placed(guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE));
        String orderId = placed.get("orderId").asText();
        Cookie support = staffSession("support@example.com", RoleCode.SUPPORT);
        Cookie catalog = staffSession("catalog@example.com", RoleCode.CATALOG_MANAGER);

        // support can read orders but not cancel them or touch refunds
        assertThat(mvc.perform(get("/api/v1/admin/orders").cookie(support)).andReturn().getResponse().getStatus())
                .isEqualTo(200);
        JsonNode found = body(mvc.perform(get("/api/v1/admin/orders?q=" + placed.get("orderNumber").asText())
                .cookie(support)).andReturn());
        assertThat(found.get("items")).hasSize(1);
        assertThat(mvc.perform(get("/api/v1/admin/orders/" + orderId).cookie(support)).andReturn()
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(postJson("/api/v1/admin/orders/" + orderId + "/cancel", Map.of()).cookie(support))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get("/api/v1/admin/refunds").cookie(support)).andReturn().getResponse().getStatus())
                .isEqualTo(403);
        // catalog managers don't see orders at all
        assertThat(mvc.perform(get("/api/v1/admin/orders").cookie(catalog)).andReturn().getResponse().getStatus())
                .isEqualTo(403);
        // the guest token is useless on admin endpoints
        assertThat(mvc.perform(get("/api/v1/admin/orders/" + orderId)
                .header("X-Guest-Token", placed.get("guestAccessToken").asText())).andReturn()
                .getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void adminFiltersOrdersByStatusDimensions() throws Exception {
        placed(guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE));
        onlineGuestOrder(1);
        JsonNode pending = body(mvc.perform(get("/api/v1/admin/orders?status=PENDING_PAYMENT").cookie(admin))
                .andReturn());
        assertThat(pending.get("items")).hasSize(1);
        assertThat(pending.get("items").get(0).get("paymentMethod").asText()).isEqualTo("ONLINE");
        JsonNode cod = body(mvc.perform(get("/api/v1/admin/orders?paymentMethod=COD&paymentStatus=NOT_REQUIRED")
                .cookie(admin)).andReturn());
        assertThat(cod.get("items")).hasSize(1);
        JsonNode byPhone = body(mvc.perform(get("/api/v1/admin/orders").param("q", "+919876543210").cookie(admin)).andReturn());
        assertThat(byPhone.get("items")).hasSize(2);
    }
}
