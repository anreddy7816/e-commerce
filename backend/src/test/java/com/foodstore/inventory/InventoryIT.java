package com.foodstore.inventory;

import com.fasterxml.jackson.databind.JsonNode;
import com.foodstore.common.security.RoleCode;
import com.foodstore.inventory.application.InventoryService;
import com.foodstore.support.CatalogFixtures;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InventoryIT extends CatalogFixtures {

    @Autowired
    private InventoryService inventory;

    private String variant;
    private LocalDate today;

    @BeforeEach
    void product() throws Exception {
        String cat = createCategory("Ghee", null).get("id").asText();
        JsonNode p = publishedProduct(cat, "Ghee", "GHEE-500", "849");
        variant = variantId(p, 0);
        today = inventory.today();
    }

    private int sellable() throws Exception {
        JsonNode page = body(mvc.perform(get("/api/v1/admin/inventory?q=GHEE-500").cookie(admin)).andReturn());
        return page.get("items").get(0).get("sellable").asInt();
    }

    private JsonNode adjust(String batchId, int delta, String type, int expectedStatus) throws Exception {
        return body(mvc.perform(postJson("/api/v1/admin/inventory/batches/" + batchId + "/adjust",
                        Map.of("qtyDelta", delta, "type", type, "reason", "test")).cookie(admin))
                .andExpect(status().is(expectedStatus)).andReturn());
    }

    @Test
    void receivingStockMakesItSellableAndWritesLedgerAndAudit() throws Exception {
        JsonNode batch = receive(variant, "b-001", 20, today.plusDays(200));
        assertThat(batch.get("batchCode").asText()).isEqualTo("B-001");
        assertThat(batch.get("qtyAvailable").asInt()).isEqualTo(20);
        assertThat(batch.get("sellable").asBoolean()).isTrue();
        assertThat(sellable()).isEqualTo(20);

        mvc.perform(get("/api/v1/admin/inventory/movements?variantId=" + variant).cookie(admin))
                .andExpect(jsonPath("$.items[0].type").value("RECEIPT"))
                .andExpect(jsonPath("$.items[0].qtyDelta").value(20))
                .andExpect(jsonPath("$.items[0].actorId").isNotEmpty());
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action = 'STOCK_RECEIVED'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void shortDatedAndQuarantinedStockIsNotSellable() throws Exception {
        receive(variant, "FRESH", 10, today.plusDays(100));
        receive(variant, "SHORT", 7, today.plusDays(10));   // inside the 30-day minimum shelf life
        receive(variant, "NODATE", 2, null);                // no best-before (allowed)
        assertThat(sellable()).isEqualTo(12);

        JsonNode row = body(mvc.perform(get("/api/v1/admin/inventory?q=GHEE-500").cookie(admin)).andReturn())
                .get("items").get(0);
        assertThat(row.get("onHand").asInt()).isEqualTo(19);
        assertThat(row.get("shortDated").asInt()).isEqualTo(7);
        assertThat(row.get("nextBestBefore").asText()).isEqualTo(today.plusDays(10).toString());

        JsonNode fresh = body(mvc.perform(get("/api/v1/admin/inventory/variants/" + variant + "/batches").cookie(admin))
                .andReturn()).get(1);   // FEFO order: SHORT, FRESH, NODATE
        assertThat(fresh.get("batchCode").asText()).isEqualTo("FRESH");
        mvc.perform(postJson("/api/v1/admin/inventory/batches/" + fresh.get("id").asText() + "/status",
                        Map.of("action", "QUARANTINE", "reason", "Quality check")).cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("QUARANTINED"));
        assertThat(sellable()).isEqualTo(2);

        mvc.perform(postJson("/api/v1/admin/inventory/batches/" + fresh.get("id").asText() + "/status",
                        Map.of("action", "RELEASE", "reason", "Passed")).cookie(admin))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        assertThat(sellable()).isEqualTo(12);
    }

    @Test
    void minimumShelfLifeIsConfigurable() throws Exception {
        receive(variant, "B1", 5, today.plusDays(20));
        assertThat(sellable()).isZero();
        jdbc.update("insert into store_settings (key, value) values ('inventory.min_remaining_shelf_days', '7'::jsonb)");
        assertThat(sellable()).isEqualTo(5);
    }

    @Test
    void adjustmentsCannotGoNegativeAndDepleteTheBatch() throws Exception {
        String batchId = receive(variant, "B1", 5, today.plusDays(200)).get("id").asText();

        JsonNode error = adjust(batchId, -6, "DAMAGE", 409);
        assertThat(error.get("code").asText()).isEqualTo("INSUFFICIENT_STOCK");

        JsonNode depleted = adjust(batchId, -5, "DAMAGE", 200);
        assertThat(depleted.get("status").asText()).isEqualTo("DEPLETED");
        JsonNode restocked = adjust(batchId, 2, "RETURN", 200);
        assertThat(restocked.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(restocked.get("qtyOnHand").asInt()).isEqualTo(2);

        adjust(batchId, 3, "DAMAGE", 400);       // damage must be negative
        adjust(batchId, 0, "ADJUSTMENT", 400);   // zero change rejected

        mvc.perform(get("/api/v1/admin/inventory/movements?batchId=" + batchId).cookie(admin))
                .andExpect(jsonPath("$.totalItems").value(3))
                .andExpect(jsonPath("$.items[0].type").value("RETURN"))
                .andExpect(jsonPath("$.items[0].qtyAfter").value(2));
    }

    @Test
    void receivingValidatesDatesAndDuplicateBatchCodes() throws Exception {
        receive(variant, "B1", 5, today.plusDays(200));
        Map<String, Object> dup = new HashMap<>(Map.of("variantId", variant, "batchCode", "b1", "qty", 1));
        mvc.perform(postJson("/api/v1/admin/inventory/batches", dup).cookie(admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BATCH_ALREADY_EXISTS"));

        Map<String, Object> expired = new HashMap<>(Map.of("variantId", variant, "batchCode", "OLD", "qty", 1,
                "bestBefore", today.minusDays(1).toString()));
        mvc.perform(postJson("/api/v1/admin/inventory/batches", expired).cookie(admin))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_BATCH"));

        Map<String, Object> badDates = new HashMap<>(Map.of("variantId", variant, "batchCode", "BAD", "qty", 1,
                "manufacturedOn", today.minusDays(5).toString(), "bestBefore", today.minusDays(6).toString()));
        mvc.perform(postJson("/api/v1/admin/inventory/batches", badDates).cookie(admin))
                .andExpect(status().isUnprocessableEntity());

        Map<String, Object> unknown = new HashMap<>(Map.of("variantId", java.util.UUID.randomUUID().toString(),
                "batchCode", "X", "qty", 1));
        mvc.perform(postJson("/api/v1/admin/inventory/batches", unknown).cookie(admin))
                .andExpect(status().isBadRequest());
    }

    @Test
    void expiryJobWritesOffExpiredBatchesOnce() throws Exception {
        String batchId = receive(variant, "B1", 8, today.plusDays(3)).get("id").asText();
        receive(variant, "B2", 4, today.plusDays(300));

        assertThat(inventory.expireBatches(today.plusDays(3))).isZero();   // best-before day itself is still OK
        assertThat(inventory.expireBatches(today.plusDays(4))).isEqualTo(1);
        assertThat(inventory.expireBatches(today.plusDays(4))).isZero();   // idempotent

        Map<String, Object> row = jdbc.queryForMap("select status, qty_on_hand from inventory_batches where id = ?::uuid",
                batchId);
        assertThat(row.get("status")).isEqualTo("EXPIRED");
        assertThat(row.get("qty_on_hand")).isEqualTo(0);
        assertThat(jdbc.queryForObject("select qty_delta from inventory_movements where type = 'WRITE_OFF_EXPIRED'",
                Integer.class)).isEqualTo(-8);
        adjust(batchId, 1, "RETURN", 409);   // nothing can be added to an expired batch
    }

    @Test
    void lowStockListShowsActiveVariantsAtOrBelowThreshold() throws Exception {
        String cat = createCategory("Honey", null).get("id").asText();
        JsonNode honey = publishedProduct(cat, "Honey", "HONEY-500", "500");
        receive(variant, "B1", 50, today.plusDays(200));
        receive(variantId(honey, 0), "H1", 3, today.plusDays(200));

        mvc.perform(get("/api/v1/admin/inventory?lowStock=true").cookie(admin))
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].sku").value("HONEY-500"))
                .andExpect(jsonPath("$.items[0].lowStock").value(true));
    }

    @Test
    void inventoryPermissions() throws Exception {
        String batchId = receive(variant, "B1", 5, today.plusDays(200)).get("id").asText();
        Cookie orderManager = staffSession("om@example.com", RoleCode.ORDER_MANAGER);   // read-only inventory
        Cookie support = staffSession("support@example.com", RoleCode.SUPPORT);
        Cookie catalogManager = staffSession("cm@example.com", RoleCode.CATALOG_MANAGER);

        mvc.perform(get("/api/v1/admin/inventory").cookie(orderManager)).andExpect(status().isOk());
        mvc.perform(postJson("/api/v1/admin/inventory/batches/" + batchId + "/adjust",
                        Map.of("qtyDelta", -1, "type", "DAMAGE", "reason", "x")).cookie(orderManager))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/inventory").cookie(support)).andExpect(status().isForbidden());
        mvc.perform(postJson("/api/v1/admin/inventory/batches/" + batchId + "/adjust",
                        Map.of("qtyDelta", -1, "type", "DAMAGE", "reason", "x")).cookie(catalogManager))
                .andExpect(status().isOk());
    }
}
