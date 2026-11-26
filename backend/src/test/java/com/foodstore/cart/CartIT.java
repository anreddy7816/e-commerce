package com.foodstore.cart;

import com.fasterxml.jackson.databind.JsonNode;
import com.foodstore.support.CatalogFixtures;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CartIT extends CatalogFixtures {

    @Autowired
    private com.foodstore.cart.application.CartService cartService;

    private String ghee;
    private String honey;
    private String honeyProductId;
    private String gheeBatch;

    @BeforeEach
    void data() throws Exception {
        String cat = createCategory("Ghee", null).get("id").asText();
        JsonNode g = publishedProduct(cat, "Ghee", "GHEE-1", "450");
        JsonNode h = publishedProduct(cat, "Honey", "HONEY-1", "300");
        ghee = variantId(g, 0);
        honey = variantId(h, 0);
        honeyProductId = h.get("id").asText();
        gheeBatch = receive(ghee, "G1", 10, LocalDate.now().plusDays(300)).get("id").asText();
        receive(honey, "H1", 4, LocalDate.now().plusDays(300));
    }

    private MvcResult setQty(String variantId, int qty, Cookie... cookies) throws Exception {
        MockHttpServletRequestBuilder req = put("/api/v1/cart/items/" + variantId).with(xsrf())
                .contentType(MediaType.APPLICATION_JSON).content(toJson(Map.of("qty", qty)));
        for (Cookie c : cookies) {
            req = req.cookie(c);
        }
        return mvc.perform(req).andReturn();
    }

    private Cookie customer(String email) throws Exception {
        return cookie(mvc.perform(postJson("/api/v1/auth/register", registration(email, null))).andReturn(), "fs_at");
    }

    @Test
    void guestCartLivesInAnHttpOnlyCookie() throws Exception {
        MvcResult first = setQty(ghee, 2);
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        Cookie cart = cookie(first, "fs_cart");
        assertThat(cart.isHttpOnly()).isTrue();
        assertThat(cart.getPath()).isEqualTo("/api/v1/cart");
        assertThat(body(first).get("itemsSubtotal").asText()).isEqualTo("900.00");

        setQty(honey, 1, cart);
        mvc.perform(get("/api/v1/cart").cookie(cart))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.itemCount").value(3))
                .andExpect(jsonPath("$.items[0].productSlug").value("ghee"))
                .andExpect(jsonPath("$.items[0].maxQty").value(10));

        // no cookie → a different (empty) cart; the token is stored only as a hash
        mvc.perform(get("/api/v1/cart")).andExpect(jsonPath("$.items.length()").value(0));
        assertThat(jdbc.queryForObject("select guest_token_hash from carts", String.class))
                .isNotEqualTo(cart.getValue()).hasSize(64);
    }

    @Test
    void quantityIsValidatedAgainstStockAndAvailability() throws Exception {
        MvcResult tooMany = setQty(honey, 5);
        assertThat(tooMany.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(tooMany).get("code").asText()).isEqualTo("OUT_OF_STOCK");
        assertThat(body(tooMany).get("available").asInt()).isEqualTo(4);

        assertThat(setQty(honey, 21).getResponse().getStatus()).isEqualTo(400);

        mvc.perform(postJson("/api/v1/admin/products/" + honeyProductId + "/status", Map.of("status", "DRAFT"))
                .cookie(admin)).andExpect(status().isOk());
        MvcResult unavailable = setQty(honey, 1);
        assertThat(unavailable.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(unavailable).get("code").asText()).isEqualTo("PRODUCT_UNAVAILABLE");
    }

    @Test
    void linesShowProblemsWhenStockDropsAfterAdding() throws Exception {
        Cookie cart = cookie(setQty(ghee, 8), "fs_cart");
        mvc.perform(postJson("/api/v1/admin/inventory/batches/" + gheeBatch + "/adjust",
                Map.of("qtyDelta", -5, "type", "DAMAGE", "reason", "broken jars")).cookie(admin))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/cart").cookie(cart))
                .andExpect(jsonPath("$.items[0].problem").value("NOT_ENOUGH_STOCK"))
                .andExpect(jsonPath("$.items[0].maxQty").value(5))
                .andExpect(jsonPath("$.hasProblems").value(true))
                .andExpect(jsonPath("$.itemsSubtotal").value("0.00"));
    }

    @Test
    void signedInCustomerCartIsPerAccount() throws Exception {
        Cookie alice = customer("alice@example.com");
        Cookie bob = customer("bob@example.com");
        MvcResult r = setQty(ghee, 1, alice);
        assertThat(cookie(r, "fs_cart")).isNull();   // no guest cookie for signed-in customers
        mvc.perform(get("/api/v1/cart").cookie(alice)).andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get("/api/v1/cart").cookie(bob)).andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void guestCartIsMergedIntoAccountCartAfterSignIn() throws Exception {
        Cookie alice = customer("alice@example.com");
        setQty(ghee, 2, alice);

        Cookie guestCart = cookie(setQty(ghee, 3), "fs_cart");
        setQty(honey, 1, guestCart);

        MvcResult merged = mvc.perform(get("/api/v1/cart").cookie(alice, guestCart)).andReturn();
        JsonNode cart = body(merged);
        assertThat(cart.get("items")).hasSize(2);
        assertThat(cart.get("items").get(0).get("qty").asInt()).isEqualTo(5);   // 2 + 3
        assertThat(cookie(merged, "fs_cart").getMaxAge()).isZero();             // cookie cleared
        assertThat(jdbc.queryForObject("select count(*) from carts", Integer.class)).isEqualTo(1);
    }

    @Test
    void expiredAccessCookieOnCartGives401SoTheClientRefreshes() throws Exception {
        mvc.perform(get("/api/v1/cart").cookie(new Cookie("fs_at", "expired.or.garbage")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void removeAndClear() throws Exception {
        Cookie cart = cookie(setQty(ghee, 1), "fs_cart");
        setQty(honey, 1, cart);
        mvc.perform(delete("/api/v1/cart/items/" + ghee).with(xsrf()).cookie(cart))
                .andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(delete("/api/v1/cart").with(xsrf()).cookie(cart))
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void abandonedGuestCartsExpire() throws Exception {
        Cookie cart = cookie(setQty(ghee, 1), "fs_cart");
        clock.advance(Duration.ofDays(31));
        mvc.perform(get("/api/v1/cart").cookie(cart)).andExpect(jsonPath("$.items.length()").value(0));
        assertThat(cartService.deleteExpiredGuestCarts()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from cart_items", Integer.class)).isZero();
    }

    // ------------------------------------------------------------------ wishlist

    @Test
    void wishlistForSignedInCustomers() throws Exception {
        Cookie alice = customer("alice@example.com");
        mvc.perform(put("/api/v1/wishlist/items/" + honeyProductId).with(xsrf()).cookie(alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Honey"))
                .andExpect(jsonPath("$[0].priceFrom").value("300.00"))
                .andExpect(jsonPath("$[0].inStock").value(true));
        // adding twice is harmless
        mvc.perform(put("/api/v1/wishlist/items/" + honeyProductId).with(xsrf()).cookie(alice))
                .andExpect(jsonPath("$.length()").value(1));

        mvc.perform(postJson("/api/v1/admin/products/" + honeyProductId + "/status", Map.of("status", "DRAFT"))
                .cookie(admin)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/wishlist").cookie(alice)).andExpect(jsonPath("$[0].available").value(false));

        mvc.perform(delete("/api/v1/wishlist/items/" + honeyProductId).with(xsrf()).cookie(alice))
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/wishlist")).andExpect(status().isUnauthorized());
    }

    @Test
    void unpublishedProductsCantBeWishlisted() throws Exception {
        Cookie alice = customer("alice@example.com");
        mvc.perform(postJson("/api/v1/admin/products/" + honeyProductId + "/status", Map.of("status", "DRAFT"))
                .cookie(admin)).andExpect(status().isOk());
        mvc.perform(put("/api/v1/wishlist/items/" + honeyProductId).with(xsrf()).cookie(alice))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/v1/wishlist/items/" + java.util.UUID.randomUUID()).with(xsrf()).cookie(alice))
                .andExpect(status().isConflict());
    }
}
