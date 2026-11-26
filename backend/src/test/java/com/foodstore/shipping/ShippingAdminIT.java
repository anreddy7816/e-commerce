package com.foodstore.shipping;

import com.fasterxml.jackson.databind.JsonNode;
import com.foodstore.common.security.RoleCode;
import com.foodstore.support.CheckoutFixtures;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ShippingAdminIT extends CheckoutFixtures {

    @Test
    void ratesNeedAZeroTierPerZoneAndAreReplacedAtomically() throws Exception {
        setupDelivery();
        mvc.perform(put("/api/v1/admin/shipping/rates").with(xsrf()).cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("rates", List.of(
                                Map.of("zone", "LOCAL", "minOrderValue", "500", "fee", "0", "codFee", "0"))))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("LOCAL")));
        // unchanged after the rejected update
        mvc.perform(get("/api/v1/admin/shipping/rates").cookie(admin)).andExpect(jsonPath("$.length()").value(5));
    }

    @Test
    void csvImportUpsertsAndReportsBadRows() throws Exception {
        String csv = """
                pincode,state_code,city,zone,cod_available,days_min,days_max,active
                500001,TS,Hyderabad,local,true,1,3,true
                012345,TS,Bad,LOCAL
                500002,XX,Bad state,LOCAL
                500003,TS,Secunderabad,LOCAL,false,abc
                """;
        JsonNode result = body(mvc.perform(post("/api/v1/admin/shipping/pincodes/import").with(xsrf()).cookie(admin)
                .contentType("text/csv").content(csv)).andExpect(status().isOk()).andReturn());
        assertThat(result.get("created").asInt()).isEqualTo(1);
        assertThat(result.get("errors")).hasSize(3);
        assertThat(result.get("errors").get(0).asText()).startsWith("Line 3");

        String update = "pincode,state_code,city,zone,cod_available\n500001,TS,Hyderabad,LOCAL,false\n";
        JsonNode second = body(mvc.perform(post("/api/v1/admin/shipping/pincodes/import").with(xsrf()).cookie(admin)
                .contentType("text/csv").content(update)).andReturn());
        assertThat(second.get("updated").asInt()).isEqualTo(1);
        mvc.perform(get("/api/v1/admin/shipping/pincodes?q=5000").cookie(admin))
                .andExpect(jsonPath("$.items[0].codAvailable").value(false))
                .andExpect(jsonPath("$.items[0].zone").value("LOCAL"));
    }

    @Test
    void onlyAdminsManageShippingAndCatalogManagersCantManageCoupons() throws Exception {
        Cookie catalogManager = staffSession("cm@example.com", RoleCode.CATALOG_MANAGER);
        mvc.perform(get("/api/v1/admin/shipping/rates").cookie(catalogManager)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/coupons").cookie(catalogManager)).andExpect(status().isForbidden());
    }

    @Test
    void couponAdministration() throws Exception {
        JsonNode created = createCoupon(coupon("diwali-25", "PERCENT", "25"));
        assertThat(created.get("code").asText()).isEqualTo("DIWALI-25");
        assertThat(created.get("live").asBoolean()).isTrue();

        mvc.perform(postJson("/api/v1/admin/coupons", coupon("Diwali-25", "FLAT", "10")).cookie(admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COUPON_CODE_EXISTS"));
        mvc.perform(postJson("/api/v1/admin/coupons", coupon("BAD", "PERCENT", "120")).cookie(admin))
                .andExpect(status().isBadRequest());
        Map<String, Object> capOnFlat = coupon("CAP", "FLAT", "50");
        capOnFlat.put("maxDiscount", "10");
        mvc.perform(postJson("/api/v1/admin/coupons", capOnFlat).cookie(admin)).andExpect(status().isBadRequest());

        Map<String, Object> disable = coupon("DIWALI-25", "PERCENT", "25");
        disable.put("status", "DISABLED");
        mvc.perform(put("/api/v1/admin/coupons/" + created.get("id").asText()).with(xsrf()).cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("version", created.get("version").asLong(), "coupon", disable))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.live").value(false));
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action like 'COUPON_%'", Integer.class))
                .isEqualTo(2);
    }
}
