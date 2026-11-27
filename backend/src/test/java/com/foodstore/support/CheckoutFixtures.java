package com.foodstore.support;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Delivery zones, rates and coupons through the admin API. Seller state defaults to TS (Telangana);
 * COD limits default to ₹199–₹3,000; fees include 18% GST (all placeholders, see StoreSettings).
 */
public abstract class CheckoutFixtures extends CatalogFixtures {

    /** LOCAL (TS): ₹40, free from ₹499, COD ₹40 · REGIONAL (KA): ₹60, free from ₹999 · REMOTE (AN): no COD. */
    protected void setupDelivery() throws Exception {
        mvc.perform(put("/api/v1/admin/shipping/rates").with(xsrf()).cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("rates", List.of(
                                rate("LOCAL", "0", "40", "40"), rate("LOCAL", "499", "0", "40"),
                                rate("REGIONAL", "0", "60", "40"), rate("REGIONAL", "999", "0", "40"),
                                rate("REMOTE", "0", "120", "0"))))))
                .andExpect(status().isOk());
        String csv = """
                pincode,state_code,city,zone,cod_available,days_min,days_max,active
                500001,TS,Hyderabad,LOCAL,true,1,3,true
                560001,KA,Bengaluru,REGIONAL,true,2,4,true
                744101,AN,Port Blair,REMOTE,false,6,10,true
                110001,DL,New Delhi,REGIONAL,true,3,6,false
                """;
        mvc.perform(post("/api/v1/admin/shipping/pincodes/import").with(xsrf()).cookie(admin)
                        .contentType("text/csv").content(csv))
                .andExpect(status().isOk());
    }

    private static Map<String, Object> rate(String zone, String min, String fee, String codFee) {
        return Map.of("zone", zone, "minOrderValue", min, "fee", fee, "codFee", codFee);
    }

    protected JsonNode createCoupon(Map<String, Object> coupon) throws Exception {
        return body(mvc.perform(postJson("/api/v1/admin/coupons", coupon).cookie(admin))
                .andExpect(status().isCreated()).andReturn());
    }

    protected static Map<String, Object> coupon(String code, String type, String value) {
        Map<String, Object> c = new HashMap<>();
        c.put("code", code);
        c.put("type", type);
        c.put("value", value);
        c.put("usageLimitPerUser", 1);
        return c;
    }

    protected static Map<String, Object> item(String variantId, int qty) {
        return Map.of("variantId", variantId, "qty", qty);
    }

    // ------------------------------------------------------------------ orders (M4)

    /** A full delivery address in Hyderabad (LOCAL zone, intra-state) unless another PIN/state is given. */
    protected static Map<String, Object> address(String pincode, String stateCode) {
        Map<String, Object> a = new HashMap<>();
        a.put("fullName", "Asha Rao");
        a.put("phone", "9876543210");
        a.put("line1", "12 Test Lane");
        a.put("city", "Hyderabad");
        a.put("stateCode", stateCode);
        a.put("pincode", pincode);
        return a;
    }

    /** Guest order body: Hyderabad address, guest contact with the given phone. */
    protected static Map<String, Object> guestOrder(List<Map<String, Object>> items, String paymentMethod,
                                                    String phone) {
        Map<String, Object> body = new HashMap<>();
        body.put("items", items);
        body.put("shippingAddress", address("500001", "TS"));
        body.put("guest", Map.of("email", "guest" + phone.substring(phone.length() - 4) + "@example.com",
                "phone", phone));
        body.put("paymentMethod", paymentMethod);
        return body;
    }

    protected org.springframework.test.web.servlet.MvcResult placeOrder(Map<String, Object> body, String idempotencyKey,
                                                                       jakarta.servlet.http.Cookie... cookies)
            throws Exception {
        var req = postJson("/api/v1/orders", body);
        if (idempotencyKey != null) {
            req = req.header("Idempotency-Key", idempotencyKey);
        }
        for (var c : cookies) {
            req = req.cookie(c);
        }
        return mvc.perform(req).andReturn();
    }

    /** Places an order and asserts 201. */
    protected JsonNode placed(Map<String, Object> body, jakarta.servlet.http.Cookie... cookies) throws Exception {
        var r = placeOrder(body, java.util.UUID.randomUUID().toString(), cookies);
        org.assertj.core.api.Assertions.assertThat(r.getResponse().getStatus())
                .as(r.getResponse().getContentAsString()).isEqualTo(201);
        return body(r);
    }
}
