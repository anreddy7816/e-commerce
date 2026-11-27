package com.foodstore.order;

import com.fasterxml.jackson.databind.JsonNode;
import com.foodstore.support.OrderFixtures;
import jakarta.servlet.http.Cookie;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OrderPlacementIT extends OrderFixtures {

    // ------------------------------------------------------------------ COD

    @Test
    void guestCodOrderIsConfirmedCommitsStockAndSnapshotsPrices() throws Exception {
        JsonNode placed = placed(guestOrder(List.of(item(ghee, 2), item(honey, 1)), "COD", GUEST_PHONE));

        assertThat(placed.get("orderNumber").asText()).matches("FS-\\d{4}-\\d{6}");
        assertThat(placed.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(placed.get("paymentStatus").asText()).isEqualTo("NOT_REQUIRED");
        assertThat(placed.get("paymentRequired").asBoolean()).isFalse();
        // ₹900 + ₹300 = ₹1,200, free delivery from ₹499, COD fee ₹40
        assertThat(placed.get("grandTotal").asText()).isEqualTo("1240.00");
        String token = placed.get("guestAccessToken").asText();
        assertThat(token).hasSizeGreaterThan(40);

        // stock left the shelves (COD commits immediately), and the ledger shows reserve + sale
        assertThat(onHand(ghee)).isEqualTo(8);
        assertThat(reserved(ghee)).isZero();
        assertThat(onHand(honey)).isEqualTo(2);
        assertThat(jdbc.queryForList("select type from inventory_movements where variant_id = ?::uuid "
                + "and reference_type = 'ORDER' order by created_at, type", String.class, ghee))
                .containsExactlyInAnyOrder("RESERVE", "COMMIT_SALE");

        JsonNode order = order(placed.get("orderId").asText(), token);
        assertThat(order.get("statuses").get("codStatus").asText()).isEqualTo("PENDING_COLLECTION");
        assertThat(order.get("statuses").get("fulfillmentStatus").asText()).isEqualTo("UNFULFILLED");
        assertThat(order.get("canCancel").asBoolean()).isTrue();
        assertThat(order.get("canPay").asBoolean()).isFalse();
        assertThat(order.get("items")).hasSize(2);
        JsonNode line = order.get("items").get(0);
        assertThat(line.get("sku").asText()).isEqualTo("GHEE-500");
        assertThat(line.get("unitPrice").asText()).isEqualTo("450.00");
        assertThat(line.get("hsnCode").asText()).isEqualTo("0405");
        assertThat(line.get("gstRate").asText()).isEqualTo("5.00");
        assertThat(order.get("amounts").get("codFee").asText()).isEqualTo("40.00");
        assertThat(order.get("shippingAddress").get("pincode").asText()).isEqualTo("500001");
        assertThat(order.get("contactPhone").asText()).isEqualTo("+919876543210");

        // a later price change doesn't touch the order's snapshot
        jdbc.update("update product_variants set price = 99, mrp = 99 where sku = 'GHEE-500'");
        assertThat(order(placed.get("orderId").asText(), token).get("items").get(0).get("unitPrice").asText())
                .isEqualTo("450.00");
    }

    @Test
    void codConfirmationEmailIsQueuedThenSentWithTheGuestLinkWhichIsThenForgotten() throws Exception {
        JsonNode placed = placed(guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE));
        String token = placed.get("guestAccessToken").asText();
        assertThat(emails.sent()).isEmpty();   // nothing is sent inside the order transaction

        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(emails.sent()).hasSize(1);
        var mail = emails.sent().get(0);
        assertThat(mail.to()).isEqualTo("guest3210@example.com");
        assertThat(mail.subject()).contains(placed.get("orderNumber").asText()).contains("confirmed");
        assertThat(mail.body()).contains("#token=" + token).contains("1 × Ghee").contains("cash on delivery");

        // after sending, the token is no longer stored anywhere in plain text
        assertThat(jdbc.queryForObject("select payload::text from notification_outbox", String.class))
                .doesNotContain(token);
        assertThat(dispatcher.dispatchDue()).isZero();
    }

    @Test
    void signedInCustomerOrdersWithSavedAddressAndPurchasedItemsLeaveTheCart() throws Exception {
        Cookie customer = customerSession("buyer@example.com", "9123456780");
        String addressId = body(mvc.perform(postJson("/api/v1/addresses", address("560001", "KA")).cookie(customer))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        mvc.perform(put("/api/v1/cart/items/" + ghee).with(xsrf()).cookie(customer)
                .contentType("application/json").content("{\"qty\":2}")).andExpect(status().isOk());
        mvc.perform(put("/api/v1/cart/items/" + honey).with(xsrf()).cookie(customer)
                .contentType("application/json").content("{\"qty\":1}")).andExpect(status().isOk());

        Map<String, Object> body = new HashMap<>();
        body.put("items", List.of(item(ghee, 2)));
        body.put("shippingAddressId", addressId);
        body.put("paymentMethod", "COD");
        JsonNode placed = placed(body, customer);
        assertThat(placed.get("guestAccessToken").isNull()).isTrue();

        // inter-state (KA): IGST, REGIONAL zone free from ₹999 → ₹60 delivery + ₹40 COD
        MvcResult r = getOrder(placed.get("orderId").asText(), null, customer);
        JsonNode order = body(r);
        assertThat(order.get("intraState").asBoolean()).isFalse();
        assertThat(order.get("amounts").get("igstTotal").asText()).isNotEqualTo("0.00");
        assertThat(order.get("amounts").get("cgstTotal").asText()).isEqualTo("0.00");
        assertThat(order.get("amounts").get("grandTotal").asText()).isEqualTo("1000.00");
        assertThat(order.get("contactEmail").asText()).isEqualTo("buyer@example.com");

        JsonNode cart = body(mvc.perform(get("/api/v1/cart").cookie(customer)).andReturn());
        assertThat(cart.get("items")).hasSize(1);
        assertThat(cart.get("items").get(0).get("variantId").asText()).isEqualTo(honey);

        JsonNode history = body(mvc.perform(get("/api/v1/orders").cookie(customer)).andExpect(status().isOk())
                .andReturn());
        assertThat(history.get("items")).hasSize(1);
        assertThat(history.get("items").get(0).get("itemCount").asInt()).isEqualTo(2);
        assertThat(history.get("items").get(0).get("firstItemName").asText()).startsWith("Ghee");
    }

    // ------------------------------------------------------------------ idempotency

    @Test
    void sameIdempotencyKeyReturnsTheFirstResponseAndPlacesOneOrder() throws Exception {
        Map<String, Object> body = guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE);
        String key = UUID.randomUUID().toString();
        MvcResult first = placeOrder(body, key);
        MvcResult second = placeOrder(body, key);
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        assertThat(second.getResponse().getStatus()).isEqualTo(201);
        assertThat(first.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("false");
        assertThat(second.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        JsonNode a = body(first);
        JsonNode b = body(second);
        assertThat(b.get("orderId")).isEqualTo(a.get("orderId"));
        assertThat(b.get("orderNumber")).isEqualTo(a.get("orderNumber"));
        assertThat(jdbc.queryForObject("select count(*) from orders", Integer.class)).isEqualTo(1);
        assertThat(onHand(ghee)).isEqualTo(9);

        // guest tokens are only stored hashed, so a replay gets a new one and the old one stops working
        String oldToken = a.get("guestAccessToken").asText();
        String newToken = b.get("guestAccessToken").asText();
        assertThat(newToken).isNotEqualTo(oldToken);
        assertThat(getOrder(a.get("orderId").asText(), oldToken).getResponse().getStatus()).isEqualTo(404);
        assertThat(getOrder(a.get("orderId").asText(), newToken).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void idempotencyKeyIsRequiredAndCantBeReusedForAnotherRequest() throws Exception {
        Map<String, Object> body = guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE);
        MvcResult missing = placeOrder(body, null);
        assertThat(missing.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(missing).get("code").asText()).isEqualTo("IDEMPOTENCY_KEY_REQUIRED");

        String key = UUID.randomUUID().toString();
        assertThat(placeOrder(body, key).getResponse().getStatus()).isEqualTo(201);
        Map<String, Object> other = guestOrder(List.of(item(ghee, 2)), "COD", GUEST_PHONE);
        MvcResult reused = placeOrder(other, key);
        assertThat(reused.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(reused).get("code").asText()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void aFailedRequestDoesNotBurnItsIdempotencyKey() throws Exception {
        Map<String, Object> body = guestOrder(List.of(item(honey, 4)), "COD", GUEST_PHONE);
        String key = UUID.randomUUID().toString();
        assertThat(placeOrder(body, key).getResponse().getStatus()).isEqualTo(409);
        receive(honey, "H2", 5, java.time.LocalDate.now().plusDays(200));
        assertThat(placeOrder(body, key).getResponse().getStatus()).isEqualTo(201);
    }

    // ------------------------------------------------------------------ rejections

    @Test
    void outOfStockRejectsTheWholeOrderAndReservesNothing() throws Exception {
        MvcResult r = placeOrder(guestOrder(List.of(item(ghee, 2), item(honey, 4)), "COD", GUEST_PHONE),
                UUID.randomUUID().toString());
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        JsonNode problem = body(r);
        assertThat(problem.get("code").asText()).isEqualTo("OUT_OF_STOCK");
        assertThat(problem.get("items").get(0).get("available").asInt()).isEqualTo(3);
        assertThat(reserved(ghee)).isZero();
        assertThat(onHand(ghee)).isEqualTo(10);
        assertThat(jdbc.queryForObject("select count(*) from orders", Integer.class)).isZero();
    }

    @Test
    void aCouponThatCantBeAppliedFailsTheOrderInsteadOfBeingIgnored() throws Exception {
        Map<String, Object> body = guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE);
        body.put("couponCode", "NOPE");
        MvcResult r = placeOrder(body, UUID.randomUUID().toString());
        assertThat(r.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(r).get("code").asText()).isEqualTo("COUPON_INVALID");
        assertThat(body(r).get("rejection").asText()).isEqualTo("NOT_FOUND");
    }

    @Test
    void codOutsideItsRulesIsRejected() throws Exception {
        Map<String, Object> remote = guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE);
        remote.put("shippingAddress", address("744101", "AN"));
        MvcResult r = placeOrder(remote, UUID.randomUUID().toString());
        assertThat(r.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(r).get("code").asText()).isEqualTo("COD_NOT_AVAILABLE");

        Map<String, Object> unserviceable = guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE);
        unserviceable.put("shippingAddress", address("110001", "DL"));   // inactive PIN code
        assertThat(body(placeOrder(unserviceable, UUID.randomUUID().toString())).get("code").asText())
                .isEqualTo("PINCODE_NOT_SERVICEABLE");
    }

    @Test
    void guestsMustGiveContactDetailsAndCantUseSavedAddresses() throws Exception {
        Map<String, Object> body = guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE);
        body.remove("guest");
        assertThat(body(placeOrder(body, UUID.randomUUID().toString())).get("code").asText())
                .isEqualTo("VALIDATION_FAILED");
        body.put("guest", Map.of("email", "a@example.com", "phone", GUEST_PHONE));
        body.remove("shippingAddress");
        body.put("shippingAddressId", UUID.randomUUID().toString());
        assertThat(placeOrder(body, UUID.randomUUID().toString()).getResponse().getStatus()).isEqualTo(401);
    }

    // ------------------------------------------------------------------ access

    @Test
    void ordersAreVisibleOnlyToTheirOwnerOrTokenHolder() throws Exception {
        JsonNode guestOrder = placed(guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE));
        String guestId = guestOrder.get("orderId").asText();
        assertThat(getOrder(guestId, null).getResponse().getStatus()).isEqualTo(404);
        assertThat(getOrder(guestId, "wrong-token").getResponse().getStatus()).isEqualTo(404);

        Cookie alice = customerSession("alice@example.com", "9000000001");
        Cookie bob = customerSession("bob@example.com", "9000000002");
        Map<String, Object> body = new HashMap<>();
        body.put("items", List.of(item(ghee, 1)));
        body.put("shippingAddress", address("500001", "TS"));
        body.put("paymentMethod", "COD");
        String aliceOrder = placed(body, alice).get("orderId").asText();
        assertThat(getOrder(aliceOrder, null, alice).getResponse().getStatus()).isEqualTo(200);
        assertThat(getOrder(aliceOrder, null, bob).getResponse().getStatus()).isEqualTo(404);
        assertThat(getOrder(aliceOrder, null).getResponse().getStatus()).isEqualTo(404);
        // a signed-in customer can't open a guest order without its token
        assertThat(getOrder(guestId, null, bob).getResponse().getStatus()).isEqualTo(404);

        // order history needs a signed-in customer
        assertThat(mvc.perform(get("/api/v1/orders")).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void firstOrderCouponsStopWorkingAfterTheFirstOrder() throws Exception {
        Map<String, Object> first = coupon("FIRST10", "PERCENT", "10");
        first.put("firstOrderOnly", true);
        first.put("usageLimitPerUser", 5);
        createCoupon(first);
        Map<String, Object> body = guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE);
        body.put("couponCode", "FIRST10");
        JsonNode placed = placed(body);
        assertThat(order(placed.get("orderId").asText(), placed.get("guestAccessToken").asText())
                .get("amounts").get("discountTotal").asText()).isEqualTo("45.00");

        MvcResult again = placeOrder(body, UUID.randomUUID().toString());
        assertThat(body(again).get("rejection").asText()).isEqualTo("FIRST_ORDER_ONLY");
    }

    // ------------------------------------------------------------------ helpers

    private Cookie customerSession(String email, String phone) throws Exception {
        MvcResult r = mvc.perform(postJson("/api/v1/auth/register", registration(email, phone)))
                .andExpect(status().isCreated()).andReturn();
        return cookie(r, "fs_at");
    }
}
