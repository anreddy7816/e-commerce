package com.foodstore.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.foodstore.support.CatalogFixtures;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PublicCatalogIT extends CatalogFixtures {

    private String pickles;
    private String vegPickles;
    private JsonNode ghee;
    private JsonNode honey;
    private JsonNode mango;

    @BeforeEach
    void catalog() throws Exception {
        String gheeCat = createCategory("Ghee", null).get("id").asText();
        String honeyCat = createCategory("Honey", null).get("id").asText();
        pickles = createCategory("Pickles", null).get("id").asText();
        vegPickles = createCategory("Veg pickles", pickles).get("id").asText();

        ghee = publishedProduct(gheeCat, "Cow Ghee", "GHEE-250", "450", "GHEE-500", "849");
        honey = publishedProduct(honeyCat, "Forest Honey", "HONEY-500", "579");
        mango = publishedProduct(vegPickles, "Mango Pickle", "MANGO-250", "229");
        createProduct(completeProduct(gheeCat, "Draft Ghee"), List.of(variant("DRAFT-1", "1", "100", "100")));

        LocalDate fresh = LocalDate.now().plusDays(200);
        receive(variantId(ghee, 0), "B1", 10, fresh);
        receive(variantId(mango, 0), "B1", 3, fresh);   // low stock (threshold 5)
        // honey: no stock
    }

    private JsonNode list(String query) throws Exception {
        return body(mvc.perform(get("/api/v1/products" + query)).andExpect(status().isOk()).andReturn());
    }

    private static List<String> names(JsonNode page) {
        List<String> names = new ArrayList<>();
        page.get("items").forEach(i -> names.add(i.get("name").asText()));
        return names;
    }

    @Test
    void onlyPublishedProductsAreListedInStockFirst() throws Exception {
        JsonNode page = list("");
        assertThat(page.get("totalItems").asInt()).isEqualTo(3);
        assertThat(names(page)).doesNotContain("Draft Ghee");
        assertThat(names(page).get(2)).isEqualTo("Forest Honey");   // out of stock last

        JsonNode gheeCard = page.get("items").get(names(page).indexOf("Cow Ghee"));
        assertThat(gheeCard.get("priceFrom").asText()).isEqualTo("450.00");
        assertThat(gheeCard.get("inStock").asBoolean()).isTrue();
        assertThat(gheeCard.get("variantCount").asInt()).isEqualTo(2);
    }

    @Test
    void fullTextAndTypoTolerantSearch() throws Exception {
        assertThat(names(list("?q=honey"))).containsExactly("Forest Honey");
        assertThat(names(list("?q=honney"))).containsExactly("Forest Honey");
        assertThat(names(list("?q=pikle"))).containsExactly("Mango Pickle");
        assertThat(names(list("?q=ingredients"))).hasSize(3);   // matches the ingredients text
        assertThat(list("?q=chocolate").get("totalItems").asInt()).isZero();
    }

    @Test
    void categoryFilterIncludesSubcategories() throws Exception {
        mvc.perform(get("/api/v1/products?category=pickles"))
                .andExpect(jsonPath("$.items[0].name").value("Mango Pickle"));
        assertThat(list("?category=unknown").get("totalItems").asInt()).isZero();
    }

    @Test
    void priceStockAndVegFiltersAndSorting() throws Exception {
        assertThat(names(list("?minPrice=300&maxPrice=600"))).containsExactlyInAnyOrder("Cow Ghee", "Forest Honey");
        assertThat(names(list("?inStock=true"))).containsExactlyInAnyOrder("Cow Ghee", "Mango Pickle");
        assertThat(names(list("?sort=price_asc&inStock=true"))).containsExactly("Mango Pickle", "Cow Ghee");
        assertThat(names(list("?sort=price_desc&inStock=true"))).containsExactly("Cow Ghee", "Mango Pickle");
        assertThat(list("?veg=NON_VEG").get("totalItems").asInt()).isZero();
        mvc.perform(get("/api/v1/products?sort=cheapest")).andExpect(status().isBadRequest());
    }

    @Test
    void paginationReportsTotals() throws Exception {
        JsonNode page1 = list("?size=2&page=0&sort=newest");
        JsonNode page2 = list("?size=2&page=1&sort=newest");
        assertThat(page1.get("totalPages").asInt()).isEqualTo(2);
        assertThat(page1.get("items")).hasSize(2);
        assertThat(page2.get("items")).hasSize(1);
        assertThat(names(page1)).doesNotContainAnyElementsOf(names(page2));
    }

    @Test
    void productPageShowsFoodInfoVariantsAndStockFlagsWithoutExactCounts() throws Exception {
        mvc.perform(get("/api/v1/products/mango-pickle"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age=60")))
                .andExpect(jsonPath("$.food.fssaiLicenseNo").value("12345678901234"))
                .andExpect(jsonPath("$.food.vegMark").value("VEG"))
                .andExpect(jsonPath("$.breadcrumb[0].slug").value("pickles"))
                .andExpect(jsonPath("$.breadcrumb[1].slug").value("veg-pickles"))
                .andExpect(jsonPath("$.variants[0].inStock").value(true))
                .andExpect(jsonPath("$.variants[0].lowStock").value(true))
                .andExpect(jsonPath("$.variants[0].availableQty").doesNotExist());
        mvc.perform(get("/api/v1/products/forest-honey"))
                .andExpect(jsonPath("$.variants[0].inStock").value(false));
    }

    @Test
    void draftAndUnknownProductsAre404() throws Exception {
        mvc.perform(get("/api/v1/products/draft-ghee")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/products/nope")).andExpect(status().isNotFound());
    }

    @Test
    void categoryTreeHidesHiddenCategoriesAndTheirChildren() throws Exception {
        mvc.perform(get("/api/v1/categories"))
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[2].children[0].slug").value("veg-pickles"));

        long version = jdbc.queryForObject("select version from categories where id = ?::uuid", Long.class, pickles);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/v1/admin/categories/" + pickles).with(xsrf()).cookie(admin)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(toJson(java.util.Map.of("version", version,
                                "category", java.util.Map.of("name", "Pickles", "status", "HIDDEN")))))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/categories")).andExpect(jsonPath("$.length()").value(2));
        assertThat(list("?category=veg-pickles").get("totalItems").asInt()).isEqualTo(1);
        assertThat(list("?category=pickles").get("totalItems").asInt()).isZero();
    }

    @Test
    void publicEndpointsIgnoreStaleSessionCookies() throws Exception {
        mvc.perform(get("/api/v1/products").cookie(new jakarta.servlet.http.Cookie("fs_at", "expired.garbage.token")))
                .andExpect(status().isOk());
    }
}
