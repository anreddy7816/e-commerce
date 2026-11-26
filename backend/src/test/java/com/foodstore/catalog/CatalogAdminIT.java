package com.foodstore.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.foodstore.common.security.RoleCode;
import com.foodstore.support.CatalogFixtures;
import jakarta.servlet.http.Cookie;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CatalogAdminIT extends CatalogFixtures {

    // ------------------------------------------------------------------ categories

    @Test
    void categorySlugIsGeneratedAndMustBeUnique() throws Exception {
        JsonNode ghee = createCategory("Ghee & Butter", null);
        assertThat(ghee.get("slug").asText()).isEqualTo("ghee-butter");

        JsonNode again = createCategory("Ghee & Butter", null);
        assertThat(again.get("slug").asText()).isEqualTo("ghee-butter-2");

        mvc.perform(postJson("/api/v1/admin/categories", Map.of("name", "X", "slug", "ghee-butter")).cookie(admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SLUG_ALREADY_EXISTS"));
        mvc.perform(postJson("/api/v1/admin/categories", Map.of("name", "X", "slug", "Bad Slug!")).cookie(admin))
                .andExpect(status().isBadRequest());
    }

    @Test
    void categoryCannotBecomeItsOwnDescendantAndDepthIsLimited() throws Exception {
        JsonNode a = createCategory("A", null);
        JsonNode b = createCategory("B", a.get("id").asText());
        JsonNode c = createCategory("C", b.get("id").asText());

        // A under C would create a cycle
        Map<String, Object> moveA = Map.of("version", a.get("version").asLong(),
                "category", Map.of("name", "A", "parentId", c.get("id").asText()));
        mvc.perform(put("/api/v1/admin/categories/" + a.get("id").asText()).with(xsrf()).cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(moveA)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_CATEGORY_PARENT"));

        // a 4th level is rejected
        Map<String, Object> d = new HashMap<>();
        d.put("name", "D");
        d.put("parentId", c.get("id").asText());
        mvc.perform(postJson("/api/v1/admin/categories", d).cookie(admin))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void staleVersionIsRejected() throws Exception {
        JsonNode cat = createCategory("Honey", null);
        String url = "/api/v1/admin/categories/" + cat.get("id").asText();
        Map<String, Object> first = Map.of("version", 0, "category", Map.of("name", "Honey (raw)"));
        mvc.perform(put(url).with(xsrf()).cookie(admin).contentType(MediaType.APPLICATION_JSON).content(toJson(first)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1));
        // a second editor still holding version 0
        mvc.perform(put(url).with(xsrf()).cookie(admin).contentType(MediaType.APPLICATION_JSON).content(toJson(first)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
    }

    @Test
    void categoryInUseCannotBeDeleted() throws Exception {
        JsonNode cat = createCategory("Pickles", null);
        createProduct(completeProduct(cat.get("id").asText(), "Lime pickle"), null);
        mvc.perform(delete("/api/v1/admin/categories/" + cat.get("id").asText()).with(xsrf()).cookie(admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CATEGORY_IN_USE"));

        JsonNode empty = createCategory("Empty", null);
        mvc.perform(delete("/api/v1/admin/categories/" + empty.get("id").asText()).with(xsrf()).cookie(admin))
                .andExpect(status().isNoContent());
    }

    // ------------------------------------------------------------------ products

    @Test
    void productIsCreatedAsDraftWithVariantsAndMoneyAsStrings() throws Exception {
        JsonNode cat = createCategory("Ghee", null);
        JsonNode p = createProduct(completeProduct(cat.get("id").asText(), "A2 Ghee"),
                List.of(variant("ghee-500", "500 ml", "949", "849.5"), variant("GHEE-1000", "1 L", "1799.00", "1599")));

        assertThat(p.get("status").asText()).isEqualTo("DRAFT");
        assertThat(p.get("slug").asText()).isEqualTo("a2-ghee");
        assertThat(p.get("variants")).hasSize(2);
        assertThat(p.get("variants").get(0).get("sku").asText()).isEqualTo("GHEE-500");
        assertThat(p.get("variants").get(0).get("price").isTextual()).isTrue();
        assertThat(p.get("variants").get(0).get("price").asText()).isEqualTo("849.50");
        assertThat(p.get("food").get("allergens").get(0).asText()).isEqualTo("milk");
        assertThat(p.get("food").get("nutrition").get("rows").get(0).get("name").asText()).isEqualTo("Energy");
        assertThat(p.get("publishBlockers")).isEmpty();

        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action in ('PRODUCT_CREATED','VARIANT_CREATED')",
                Integer.class)).isEqualTo(3);
    }

    @Test
    void priceAboveMrpAndDuplicateSkuAreRejected() throws Exception {
        JsonNode cat = createCategory("Ghee", null);
        JsonNode p = createProduct(completeProduct(cat.get("id").asText(), "Ghee"),
                List.of(variant("SKU-1", "500 ml", "500", "450")));
        String id = p.get("id").asText();

        mvc.perform(postJson("/api/v1/admin/products/" + id + "/variants", variant("SKU-2", "1 L", "500", "501"))
                        .cookie(admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(postJson("/api/v1/admin/products/" + id + "/variants", variant("sku-1", "1 L", "900", "800"))
                        .cookie(admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SKU_ALREADY_EXISTS"));
    }

    @Test
    void publishingRequiresLabelFieldsTaxAndAnActiveVariant() throws Exception {
        JsonNode cat = createCategory("Honey", null);
        Map<String, Object> incomplete = new HashMap<>();
        incomplete.put("categoryId", cat.get("id").asText());
        incomplete.put("name", "Honey");
        JsonNode p = createProduct(incomplete, null);
        assertThat(p.get("publishBlockers").toString())
                .contains("ingredients", "manufacturerName", "fssaiLicenseNo", "gstRate", "at least one active variant");

        mvc.perform(postJson("/api/v1/admin/products/" + p.get("id").asText() + "/status", Map.of("status", "ACTIVE"))
                        .cookie(admin))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_PUBLISHABLE"));
    }

    @Test
    void publishUnpublishArchiveLifecycle() throws Exception {
        JsonNode cat = createCategory("Oils", null);
        JsonNode p = publishedProduct(cat.get("id").asText(), "Groundnut oil", "OIL-1", "350");
        String id = p.get("id").asText();
        assertThat(p.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(p.get("publishedAt").isNull()).isFalse();

        mvc.perform(postJson("/api/v1/admin/products/" + id + "/status", Map.of("status", "ARCHIVED")).cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ARCHIVED"));
        mvc.perform(postJson("/api/v1/admin/products/" + id + "/status", Map.of("status", "ACTIVE")).cookie(admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));
        mvc.perform(postJson("/api/v1/admin/products/" + id + "/status", Map.of("status", "DRAFT")).cookie(admin))
                .andExpect(status().isOk());
    }

    @Test
    void lastActiveVariantOfPublishedProductCannotBeDeactivated() throws Exception {
        JsonNode cat = createCategory("Oils", null);
        JsonNode p = publishedProduct(cat.get("id").asText(), "Coconut oil", "COCO-1", "280");
        JsonNode v = p.get("variants").get(0);
        Map<String, Object> deactivate = variant("COCO-1", "500 ml", "280", "280");
        deactivate.put("status", "INACTIVE");
        mvc.perform(put("/api/v1/admin/variants/" + v.get("id").asText()).with(xsrf()).cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("version", v.get("version").asLong(), "variant", deactivate))))
                .andExpect(status().isConflict());
    }

    @Test
    void productUpdateChangesFieldsAndIsAudited() throws Exception {
        JsonNode cat = createCategory("Ghee", null);
        JsonNode p = createProduct(completeProduct(cat.get("id").asText(), "Ghee"), null);
        Map<String, Object> changed = completeProduct(cat.get("id").asText(), "Desi Ghee");
        changed.put("slug", "desi-ghee");
        changed.put("gstRate", "12.00");
        mvc.perform(put("/api/v1/admin/products/" + p.get("id").asText()).with(xsrf()).cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("version", p.get("version").asLong(), "product", changed))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value("desi-ghee"))
                .andExpect(jsonPath("$.gstRate").value("12.00"));
        String after = jdbc.queryForObject(
                "select after::text from audit_logs where action = 'PRODUCT_UPDATED'", String.class);
        assertThat(after).contains("12.00").contains("desi-ghee");
    }

    @Test
    void adminSearchFindsBySkuAndFiltersByStatus() throws Exception {
        JsonNode cat = createCategory("Ghee", null);
        publishedProduct(cat.get("id").asText(), "Cow ghee", "COW-500", "500");
        createProduct(completeProduct(cat.get("id").asText(), "Buffalo ghee"), List.of(variant("BUF-500", "500", "400", "400")));

        mvc.perform(get("/api/v1/admin/products?q=buf-5").cookie(admin))
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].name").value("Buffalo ghee"));
        mvc.perform(get("/api/v1/admin/products?status=ACTIVE").cookie(admin))
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].priceFrom").value("500.00"));
    }

    // ------------------------------------------------------------------ permissions

    @Test
    void onlyStaffWithCatalogPermissionCanManageCatalog() throws Exception {
        Cookie support = staffSession("support@example.com", RoleCode.SUPPORT);
        Cookie orders = staffSession("orders@example.com", RoleCode.ORDER_MANAGER);
        Cookie catalogManager = staffSession("catalog@example.com", RoleCode.CATALOG_MANAGER);

        mvc.perform(postJson("/api/v1/admin/categories", Map.of("name", "X")).cookie(support))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mvc.perform(get("/api/v1/admin/products").cookie(orders)).andExpect(status().isForbidden());
        mvc.perform(postJson("/api/v1/admin/categories", Map.of("name", "X")).cookie(catalogManager))
                .andExpect(status().isCreated());

        // customers can't reach admin endpoints at all
        var reg = mvc.perform(postJson("/api/v1/auth/register", registration("c@example.com", null))).andReturn();
        mvc.perform(get("/api/v1/admin/products").cookie(cookie(reg, "fs_at"))).andExpect(status().isUnauthorized());
    }
}
