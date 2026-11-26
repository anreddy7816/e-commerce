package com.foodstore.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.foodstore.common.security.RoleCode;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Builds catalog and stock data through the real admin API (so tests exercise validation and audit too). */
public abstract class CatalogFixtures extends IntegrationTest {

    protected Cookie admin;

    @BeforeEach
    void adminSession() throws Exception {
        admin = staffSession("catalog-admin@example.com", RoleCode.ADMIN);
    }

    protected JsonNode createCategory(String name, String parentId) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("parentId", parentId);
        return body(mvc.perform(postJson("/api/v1/admin/categories", body).cookie(admin))
                .andExpect(status().isCreated()).andReturn());
    }

    /** A product with every field needed to publish. */
    protected static Map<String, Object> completeProduct(String categoryId, String name) {
        Map<String, Object> p = new HashMap<>();
        p.put("categoryId", categoryId);
        p.put("name", name);
        p.put("shortDescription", "Test product " + name);
        p.put("hsnCode", "0405");
        p.put("gstRate", "5.00");
        p.put("ingredients", "Test ingredients");
        p.put("allergens", List.of("milk"));
        p.put("vegMark", "VEG");
        p.put("manufacturerName", "Test Foods");
        p.put("manufacturerAddress", "1 Test Street, Hyderabad 500001");
        p.put("fssaiLicenseNo", "12345678901234");
        p.put("nutrition", Map.of("basis", "per 100 g",
                "rows", List.of(Map.of("name", "Energy", "value", "100", "unit", "kcal"))));
        return p;
    }

    protected static Map<String, Object> variant(String sku, String name, String mrp, String price) {
        Map<String, Object> v = new HashMap<>();
        v.put("sku", sku);
        v.put("name", name);
        v.put("netQuantityValue", "500");
        v.put("unit", "ML");
        v.put("mrp", mrp);
        v.put("price", price);
        v.put("weightGrams", 600);
        v.put("lowStockThreshold", 5);
        return v;
    }

    protected JsonNode createProduct(Map<String, Object> product, List<Map<String, Object>> variants) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("product", product);
        body.put("variants", variants == null ? new ArrayList<>() : variants);
        return body(mvc.perform(postJson("/api/v1/admin/products", body).cookie(admin))
                .andExpect(status().isCreated()).andReturn());
    }

    protected JsonNode publish(String productId) throws Exception {
        return body(mvc.perform(postJson("/api/v1/admin/products/" + productId + "/status",
                Map.of("status", "ACTIVE")).cookie(admin)).andExpect(status().isOk()).andReturn());
    }

    /** Category + published product with one variant per (sku, price). Returns the product JSON. */
    protected JsonNode publishedProduct(String categoryId, String name, String... skuPricePairs) throws Exception {
        List<Map<String, Object>> variants = new ArrayList<>();
        for (int i = 0; i < skuPricePairs.length; i += 2) {
            String price = skuPricePairs[i + 1];
            variants.add(variant(skuPricePairs[i], "Size " + i, price, price));
        }
        JsonNode product = createProduct(completeProduct(categoryId, name), variants);
        return publish(product.get("id").asText());
    }

    protected JsonNode receive(String variantId, String batchCode, int qty, LocalDate bestBefore) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("variantId", variantId);
        body.put("batchCode", batchCode);
        body.put("qty", qty);
        body.put("manufacturedOn", LocalDate.now().minusDays(10).toString());
        body.put("bestBefore", bestBefore == null ? null : bestBefore.toString());
        return body(mvc.perform(postJson("/api/v1/admin/inventory/batches", body).cookie(admin))
                .andExpect(status().isCreated()).andReturn());
    }

    protected static String variantId(JsonNode product, int index) {
        return product.get("variants").get(index).get("id").asText();
    }
}
