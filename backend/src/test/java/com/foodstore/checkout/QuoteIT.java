package com.foodstore.checkout;

import com.fasterxml.jackson.databind.JsonNode;
import com.foodstore.support.CheckoutFixtures;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class QuoteIT extends CheckoutFixtures {

    private String gheeCategory;
    private String ghee;      // ₹450, GST 5%
    private String honey;     // ₹300
    private String draft;

    @BeforeEach
    void data() throws Exception {
        setupDelivery();
        gheeCategory = createCategory("Ghee", null).get("id").asText();
        String honeyCat = createCategory("Honey", null).get("id").asText();
        ghee = variantId(publishedProduct(gheeCategory, "Ghee", "GHEE-250", "450"), 0);
        honey = variantId(publishedProduct(honeyCat, "Honey", "HONEY-250", "300"), 0);
        draft = variantId(createProduct(completeProduct(honeyCat, "Draft"),
                List.of(variant("DRAFT-1", "1", "100", "100"))), 0);
        LocalDate fresh = LocalDate.now().plusDays(300);
        receive(ghee, "G1", 50, fresh);
        receive(honey, "H1", 5, fresh);
        receive(draft, "D1", 5, fresh);
    }

    private MvcResult quote(Map<String, Object> body, Cookie... cookies) throws Exception {
        var req = postJson("/api/v1/checkout/quote", body);
        for (Cookie c : cookies) {
            req = req.cookie(c);
        }
        return mvc.perform(req).andReturn();
    }

    private JsonNode ok(Map<String, Object> body, Cookie... cookies) throws Exception {
        MvcResult r = quote(body, cookies);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return body(r);
    }

    private static Map<String, Object> basket(Object... itemsThenExtras) {
        Map<String, Object> body = new HashMap<>();
        body.put("items", itemsThenExtras[0]);
        for (int i = 1; i < itemsThenExtras.length; i += 2) {
            body.put((String) itemsThenExtras[i], itemsThenExtras[i + 1]);
        }
        return body;
    }

    // ------------------------------------------------------------------ delivery & tax

    @Test
    void withoutDestinationShippingIsNotCalculatedAndTaxIsEstimated() throws Exception {
        JsonNode q = ok(basket(List.of(item(ghee, 2))));
        assertThat(q.get("itemsSubtotal").asText()).isEqualTo("900.00");
        assertThat(q.get("shippingCalculated").asBoolean()).isFalse();
        assertThat(q.get("deliveryFee").isNull()).isTrue();
        assertThat(q.get("cod").get("available").asBoolean()).isFalse();
        assertThat(q.get("grandTotal").asText()).isEqualTo("900.00");
        assertThat(q.get("cgstTotal").asText()).isEqualTo("21.43");   // 42.86 split
    }

    @Test
    void localDeliveryFeeTiers() throws Exception {
        JsonNode small = ok(basket(List.of(item(honey, 1)), "pincode", "500001"));
        assertThat(small.get("deliveryFee").asText()).isEqualTo("40.00");
        assertThat(small.get("grandTotal").asText()).isEqualTo("340.00");
        assertThat(small.get("delivery").get("estimatedDaysMax").asInt()).isEqualTo(3);
        assertThat(small.get("intraState").asBoolean()).isTrue();

        JsonNode big = ok(basket(List.of(item(ghee, 2)), "pincode", "500001"));
        assertThat(big.get("deliveryFee").asText()).isEqualTo("0.00");
    }

    @Test
    void interStateDeliveryUsesIgst() throws Exception {
        JsonNode q = ok(basket(List.of(item(ghee, 1)), "shippingAddress", Map.of("stateCode", "KA", "pincode", "560001")));
        assertThat(q.get("intraState").asBoolean()).isFalse();
        assertThat(q.get("igstTotal").asText()).isNotEqualTo("0.00");
        assertThat(q.get("cgstTotal").asText()).isEqualTo("0.00");
        assertThat(q.get("deliveryFee").asText()).isEqualTo("60.00");
    }

    @Test
    void unknownInactiveOrMismatchedPincodesAreRejected() throws Exception {
        MvcResult unknown = quote(basket(List.of(item(ghee, 1)), "pincode", "999999"));
        assertThat(unknown.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(unknown).get("code").asText()).isEqualTo("PINCODE_NOT_SERVICEABLE");

        assertThat(quote(basket(List.of(item(ghee, 1)), "pincode", "110001")).getResponse().getStatus())
                .isEqualTo(422);   // imported as inactive

        MvcResult mismatch = quote(basket(List.of(item(ghee, 1)),
                "shippingAddress", Map.of("stateCode", "KA", "pincode", "500001")));
        assertThat(mismatch.getResponse().getStatus()).isEqualTo(400);
    }

    // ------------------------------------------------------------------ COD

    @Test
    void codAddsFeeWhenEligible() throws Exception {
        JsonNode q = ok(basket(List.of(item(ghee, 1)), "pincode", "500001", "paymentMethod", "COD"));
        assertThat(q.get("cod").get("available").asBoolean()).isTrue();
        assertThat(q.get("codFee").asText()).isEqualTo("40.00");
        assertThat(q.get("grandTotal").asText()).isEqualTo("530.00");   // 450 + 40 delivery + 40 COD
    }

    @Test
    void codIsRefusedOutsideRulesWithAReason() throws Exception {
        MvcResult noCodPin = quote(basket(List.of(item(ghee, 1)), "pincode", "744101", "paymentMethod", "COD"));
        assertThat(noCodPin.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(noCodPin).get("code").asText()).isEqualTo("COD_NOT_AVAILABLE");

        // over the ₹3,000 limit (7 × 450 = 3,150)
        MvcResult tooBig = quote(basket(List.of(item(ghee, 7)), "pincode", "500001", "paymentMethod", "COD"));
        assertThat(tooBig.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(tooBig).get("detail").asText()).contains("3000");

        // the same basket paid online is fine and reports why COD is off
        JsonNode online = ok(basket(List.of(item(ghee, 7)), "pincode", "500001"));
        assertThat(online.get("cod").get("available").asBoolean()).isFalse();
        assertThat(online.get("cod").get("reason").asText()).contains("up to");

        jdbc.update("insert into store_settings (key, value) values ('cod.enabled', 'false'::jsonb)");
        assertThat(quote(basket(List.of(item(ghee, 1)), "pincode", "500001", "paymentMethod", "COD"))
                .getResponse().getStatus()).isEqualTo(422);
    }

    // ------------------------------------------------------------------ stock

    @Test
    void outOfStockAndUnavailableItemsAreAllReported() throws Exception {
        MvcResult shortStock = quote(basket(List.of(item(honey, 6), item(ghee, 1))));
        assertThat(shortStock.getResponse().getStatus()).isEqualTo(409);
        JsonNode problem = body(shortStock);
        assertThat(problem.get("code").asText()).isEqualTo("OUT_OF_STOCK");
        assertThat(problem.get("items").get(0).get("available").asInt()).isEqualTo(5);

        MvcResult unavailable = quote(basket(List.of(item(draft, 1), item(UUID.randomUUID().toString(), 1))));
        assertThat(unavailable.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(unavailable).get("code").asText()).isEqualTo("PRODUCT_UNAVAILABLE");
        assertThat(body(unavailable).get("items")).hasSize(2);
    }

    @Test
    void duplicateLinesAreMergedAndLimitsApply() throws Exception {
        JsonNode q = ok(basket(List.of(item(ghee, 2), item(ghee, 3))));
        assertThat(q.get("lines")).hasSize(1);
        assertThat(q.get("lines").get(0).get("qty").asInt()).isEqualTo(5);
        assertThat(quote(basket(List.of(item(ghee, 15), item(ghee, 10)))).getResponse().getStatus()).isEqualTo(422);
    }

    @Test
    void clientSuppliedTotalsAreIgnored() throws Exception {
        JsonNode q = ok(basket(List.of(item(ghee, 1)), "grandTotal", "1.00", "unitPrice", "1.00"));
        assertThat(q.get("grandTotal").asText()).isEqualTo("450.00");
    }

    // ------------------------------------------------------------------ coupons

    @Test
    void validCouponIsAppliedAndInvalidOnesExplainWhy() throws Exception {
        createCoupon(coupon("SAVE10", "PERCENT", "10"));
        JsonNode applied = ok(basket(List.of(item(ghee, 2)), "couponCode", "save10"));
        assertThat(applied.get("coupon").get("applied").asBoolean()).isTrue();
        assertThat(applied.get("discountTotal").asText()).isEqualTo("90.00");
        assertThat(applied.get("grandTotal").asText()).isEqualTo("810.00");
        assertThat(applied.get("lines").get(0).get("discount").asText()).isEqualTo("90.00");

        JsonNode unknown = ok(basket(List.of(item(ghee, 1)), "couponCode", "NOPE"));
        assertThat(unknown.get("coupon").get("applied").asBoolean()).isFalse();
        assertThat(unknown.get("coupon").get("rejection").asText()).isEqualTo("NOT_FOUND");
        assertThat(unknown.get("grandTotal").asText()).isEqualTo("450.00");
    }

    @Test
    void minimumOrderValueAndCategoryRestriction() throws Exception {
        Map<String, Object> flat = coupon("FLAT100", "FLAT", "100");
        flat.put("minOrderValue", "999");
        createCoupon(flat);
        JsonNode tooSmall = ok(basket(List.of(item(ghee, 2)), "couponCode", "FLAT100"));
        assertThat(tooSmall.get("coupon").get("rejection").asText()).isEqualTo("MIN_ORDER_NOT_MET");
        assertThat(tooSmall.get("coupon").get("message").asText()).contains("99.00");

        Map<String, Object> gheeOnly = coupon("GHEE20", "PERCENT", "20");
        gheeOnly.put("applicableCategoryIds", List.of(gheeCategory));
        createCoupon(gheeOnly);
        JsonNode mixed = ok(basket(List.of(item(ghee, 1), item(honey, 1)), "couponCode", "GHEE20"));
        assertThat(mixed.get("discountTotal").asText()).isEqualTo("90.00");   // 20% of the ghee only
        JsonNode honeyOnly = ok(basket(List.of(item(honey, 1)), "couponCode", "GHEE20"));
        assertThat(honeyOnly.get("coupon").get("rejection").asText()).isEqualTo("NO_ELIGIBLE_ITEMS");
    }

    @Test
    void freeShippingCoupon() throws Exception {
        createCoupon(coupon("FREESHIP", "FREE_SHIPPING", "0"));
        JsonNode q = ok(basket(List.of(item(honey, 1)), "pincode", "500001", "couponCode", "FREESHIP"));
        assertThat(q.get("deliveryFee").asText()).isEqualTo("0.00");
        assertThat(q.get("coupon").get("freeShipping").asBoolean()).isTrue();
        assertThat(q.get("grandTotal").asText()).isEqualTo("300.00");
    }

    @Test
    void expiredDisabledAndExhaustedCouponsAreNotApplied() throws Exception {
        Map<String, Object> expired = coupon("OLD", "FLAT", "50");
        expired.put("startsAt", Instant.now().minus(10, ChronoUnit.DAYS).toString());
        expired.put("endsAt", Instant.now().minus(1, ChronoUnit.DAYS).toString());
        createCoupon(expired);
        assertThat(ok(basket(List.of(item(ghee, 1)), "couponCode", "OLD")).get("coupon").get("rejection").asText())
                .isEqualTo("NOT_ACTIVE");

        Map<String, Object> limited = coupon("ONCE", "FLAT", "50");
        limited.put("usageLimitTotal", 1);
        createCoupon(limited);
        jdbc.update("update coupons set used_count = 1 where code = 'ONCE'");
        assertThat(ok(basket(List.of(item(ghee, 1)), "couponCode", "ONCE")).get("coupon").get("rejection").asText())
                .isEqualTo("USAGE_LIMIT_REACHED");
    }

    @Test
    void perCustomerLimitCountsPreviousUsesByPhone() throws Exception {
        JsonNode c = createCoupon(coupon("ONEPER", "FLAT", "50"));
        Map<String, Object> guest = Map.of("phone", "9876543210");
        assertThat(ok(basket(List.of(item(ghee, 1)), "couponCode", "ONEPER", "guest", guest))
                .get("coupon").get("applied").asBoolean()).isTrue();

        // a real (COD) order by the same phone uses the coupon
        Map<String, Object> order = guestOrder(List.of(item(ghee, 1)), "COD", "9876543210");
        order.put("couponCode", "ONEPER");
        placed(order);
        assertThat(jdbc.queryForObject("select used_count from coupons where id = ?::uuid", Integer.class,
                c.get("id").asText())).isEqualTo(1);
        assertThat(ok(basket(List.of(item(ghee, 1)), "couponCode", "ONEPER", "guest", guest))
                .get("coupon").get("rejection").asText()).isEqualTo("ALREADY_USED");
    }

    @Test
    void firstOrderCouponNeedsAnIdentifiedCustomer() throws Exception {
        Map<String, Object> first = coupon("FIRST", "PERCENT", "10");
        first.put("firstOrderOnly", true);
        createCoupon(first);
        assertThat(ok(basket(List.of(item(ghee, 1)), "couponCode", "FIRST")).get("coupon").get("rejection").asText())
                .isEqualTo("SIGN_IN_REQUIRED");
        assertThat(ok(basket(List.of(item(ghee, 1)), "couponCode", "FIRST", "guest", Map.of("phone", "9876543210")))
                .get("coupon").get("applied").asBoolean()).isTrue();
    }

    // ------------------------------------------------------------------ saved addresses

    @Test
    void savedAddressIsUsedForSignedInCustomersOnlyTheirOwn() throws Exception {
        Cookie alice = cookie(mvc.perform(postJson("/api/v1/auth/register", registration("alice@example.com", null)))
                .andReturn(), "fs_at");
        Cookie bob = cookie(mvc.perform(postJson("/api/v1/auth/register", registration("bob@example.com", null)))
                .andReturn(), "fs_at");
        Map<String, Object> address = new HashMap<>(Map.of("fullName", "Alice", "phone", "9876543210",
                "line1", "1 Main Rd", "city", "Bengaluru", "stateCode", "KA", "pincode", "560001"));
        String addressId = body(mvc.perform(postJson("/api/v1/addresses", address).cookie(alice))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();

        JsonNode q = ok(basket(List.of(item(ghee, 1)), "shippingAddressId", addressId), alice);
        assertThat(q.get("delivery").get("stateCode").asText()).isEqualTo("KA");

        assertThat(quote(basket(List.of(item(ghee, 1)), "shippingAddressId", addressId), bob)
                .getResponse().getStatus()).isEqualTo(404);
        assertThat(quote(basket(List.of(item(ghee, 1)), "shippingAddressId", addressId))
                .getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void pincodeCheckIsPublic() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/v1/shipping/pincodes/744101"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceable").value(true))
                .andExpect(jsonPath("$.codAvailable").value(false));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/v1/shipping/pincodes/123456"))
                .andExpect(jsonPath("$.serviceable").value(false));
    }
}
