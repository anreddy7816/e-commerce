package com.foodstore.cart.api;

import com.foodstore.cart.application.CartService;
import com.foodstore.cart.application.CartService.CartView;
import com.foodstore.cart.application.CartService.Owner;
import com.foodstore.cart.application.CartService.Result;
import com.foodstore.common.security.CurrentUser;
import com.foodstore.common.security.SecurityProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Cart for guests and signed-in customers. Guests are identified by the HttpOnly {@code fs_cart} cookie,
 * which is created on the first add and removed once the cart is merged after signing in.
 */
@RestController
@RequestMapping("/api/v1/cart")
@Tag(name = "Cart")
public class CartController {

    static final String GUEST_COOKIE = "fs_cart";
    private static final String COOKIE_PATH = "/api/v1/cart";

    private final CartService carts;
    private final SecurityProperties security;

    public CartController(CartService carts, SecurityProperties security) {
        this.carts = carts;
        this.security = security;
    }

    public record QuantityRequest(@Min(1) @Max(20) int qty) {
    }

    @GetMapping
    @Operation(summary = "The current cart with live prices and stock problems per line")
    public CartView get(@CookieValue(name = GUEST_COOKIE, required = false) String guestToken,
                        HttpServletResponse response) {
        return respond(carts.view(owner(guestToken)), response);
    }

    @PutMapping("/items/{variantId}")
    @Operation(summary = "Set the quantity of an item (adds it if not in the cart)")
    public CartView setQuantity(@PathVariable UUID variantId, @Valid @RequestBody QuantityRequest body,
                                @CookieValue(name = GUEST_COOKIE, required = false) String guestToken,
                                HttpServletResponse response) {
        return respond(carts.setQuantity(owner(guestToken), variantId, body.qty()), response);
    }

    @DeleteMapping("/items/{variantId}")
    public CartView remove(@PathVariable UUID variantId,
                           @CookieValue(name = GUEST_COOKIE, required = false) String guestToken,
                           HttpServletResponse response) {
        return respond(carts.remove(owner(guestToken), variantId), response);
    }

    @DeleteMapping
    @Operation(summary = "Empty the cart")
    public CartView clear(@CookieValue(name = GUEST_COOKIE, required = false) String guestToken,
                          HttpServletResponse response) {
        return respond(carts.clear(owner(guestToken)), response);
    }

    private static Owner owner(String guestToken) {
        return new Owner(CurrentUser.idOrNull(), guestToken);
    }

    private CartView respond(Result result, HttpServletResponse response) {
        if (result.guestToken() != null) {
            setCookie(response, result.guestToken(), CartService.GUEST_CART_TTL.toSeconds());
        } else if (result.clearGuestCookie()) {
            setCookie(response, "", 0);
        }
        return result.cart();
    }

    private void setCookie(HttpServletResponse response, String value, long maxAgeSeconds) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(GUEST_COOKIE, value)
                .httpOnly(true).secure(security.cookieSecure()).sameSite("Lax").path(COOKIE_PATH)
                .maxAge(maxAgeSeconds).build().toString());
    }
}
