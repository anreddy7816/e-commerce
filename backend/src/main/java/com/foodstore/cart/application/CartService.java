package com.foodstore.cart.application;

import com.foodstore.cart.domain.Cart;
import com.foodstore.cart.domain.CartItem;
import com.foodstore.cart.infra.CartItemRepository;
import com.foodstore.cart.infra.CartRepository;
import com.foodstore.catalog.application.VariantLookup;
import com.foodstore.catalog.application.VariantLookup.VariantInfo;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.money.Money;
import com.foodstore.common.util.Hashing;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Carts for signed-in customers and guests. A guest cart is found by the hash of the token in its cookie and
 * is merged into the customer's cart the first time they use the cart while signed in.
 */
@Service
public class CartService {

    public static final int MAX_LINES = 50;
    public static final Duration GUEST_CART_TTL = Duration.ofDays(30);

    private final CartRepository carts;
    private final CartItemRepository items;
    private final VariantLookup variants;
    private final Clock clock;

    public CartService(CartRepository carts, CartItemRepository items, VariantLookup variants, Clock clock) {
        this.carts = carts;
        this.items = items;
        this.variants = variants;
        this.clock = clock;
    }

    /** Who the cart belongs to: a signed-in user, or the raw guest token from the cookie (either may be null). */
    public record Owner(UUID userId, String guestToken) {
    }

    /** Why a line can't be bought as it is. */
    public enum LineProblem { UNAVAILABLE, OUT_OF_STOCK, NOT_ENOUGH_STOCK }

    public record CartLine(UUID variantId, UUID productId, String productName, String productSlug,
                           String variantName, String sku, String thumbUrl, BigDecimal mrp, BigDecimal unitPrice,
                           int qty, BigDecimal lineTotal, int maxQty, LineProblem problem) {
    }

    /** {@code itemsSubtotal} counts only lines without problems; delivery, coupons and tax come from the quote. */
    public record CartView(List<CartLine> items, int itemCount, BigDecimal itemsSubtotal, boolean hasProblems) {
    }

    /**
     * @param guestToken       a new raw guest token to set in the cookie (only when a guest cart was created)
     * @param clearGuestCookie the guest cart was merged into the user's cart; remove the cookie
     */
    public record Result(CartView cart, String guestToken, boolean clearGuestCookie) {
    }

    // ------------------------------------------------------------------ operations

    @Transactional
    public Result view(Owner owner) {
        boolean merged = mergeIfNeeded(owner);
        Optional<Cart> cart = find(owner);
        touch(cart);
        return new Result(cart.map(this::render).orElse(empty()), null, merged);
    }

    /** Sets the quantity of a variant (adds it if missing). Quantity must not exceed sellable stock. */
    @Transactional
    public Result setQuantity(Owner owner, UUID variantId, int qty) {
        if (qty < 1 || qty > CartItem.MAX_QTY) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Quantity must be between 1 and " + CartItem.MAX_QTY);
        }
        VariantInfo v = variants.find(variantId).filter(VariantInfo::purchasable)
                .orElseThrow(() -> new ApiException(ErrorCode.PRODUCT_UNAVAILABLE, "This item is not available"));
        if (qty > v.available()) {
            throw new ApiException(ErrorCode.OUT_OF_STOCK,
                    v.available() == 0 ? "This item is out of stock" : "Only " + v.available() + " left in stock",
                    Map.of("available", v.available()));
        }
        boolean merged = mergeIfNeeded(owner);
        String newToken = null;
        Cart cart = find(owner).orElse(null);
        if (cart == null) {
            if (owner.userId() != null) {
                cart = createUserCart(owner.userId());
            } else {
                newToken = Hashing.randomToken(32);
                cart = carts.save(Cart.forGuest(Hashing.sha256Hex(newToken), clock.instant().plus(GUEST_CART_TTL)));
            }
        }
        Optional<CartItem> existing = items.findByCartIdAndVariantId(cart.getId(), variantId);
        if (existing.isPresent()) {
            existing.get().setQty(qty);
        } else {
            if (items.countByCartId(cart.getId()) >= MAX_LINES) {
                throw new ApiException(ErrorCode.LIMIT_EXCEEDED, "A cart can hold at most " + MAX_LINES + " items");
            }
            items.save(new CartItem(cart.getId(), variantId, qty));
        }
        touch(Optional.of(cart));
        items.flush();
        return new Result(render(cart), newToken, merged);
    }

    @Transactional
    public Result remove(Owner owner, UUID variantId) {
        boolean merged = mergeIfNeeded(owner);
        Optional<Cart> cart = find(owner);
        cart.flatMap(c -> items.findByCartIdAndVariantId(c.getId(), variantId)).ifPresent(items::delete);
        items.flush();
        return new Result(cart.map(this::render).orElse(empty()), null, merged);
    }

    @Transactional
    public Result clear(Owner owner) {
        boolean merged = mergeIfNeeded(owner);
        find(owner).ifPresent(c -> items.deleteAllInCart(c.getId()));
        return new Result(empty(), null, merged);
    }

    /** After an order is placed: the ordered variants leave the customer's cart (other items stay). */
    @Transactional
    public void removePurchased(UUID userId, java.util.Collection<UUID> variantIds) {
        if (userId == null || variantIds.isEmpty()) {
            return;
        }
        carts.findByUserId(userId).ifPresent(c -> items.deleteVariants(c.getId(), variantIds));
    }

    /** Daily clean-up of abandoned guest carts. */
    @Transactional
    public int deleteExpiredGuestCarts() {
        return carts.deleteExpiredGuestCarts(clock.instant());
    }

    // ------------------------------------------------------------------ helpers

    private Optional<Cart> find(Owner owner) {
        if (owner.userId() != null) {
            return carts.findByUserId(owner.userId());
        }
        if (owner.guestToken() != null && !owner.guestToken().isBlank()) {
            return carts.findByGuestTokenHash(Hashing.sha256Hex(owner.guestToken()))
                    .filter(c -> c.getExpiresAt() == null || c.getExpiresAt().isAfter(clock.instant()));
        }
        return Optional.empty();
    }

    /**
     * Signed in with a guest cookie present: move the guest items into the user's cart (quantities added,
     * capped at the per-item maximum) and delete the guest cart. Returns true if the cookie should be cleared.
     */
    private boolean mergeIfNeeded(Owner owner) {
        if (owner.userId() == null || owner.guestToken() == null || owner.guestToken().isBlank()) {
            return false;
        }
        Optional<Cart> guest = carts.findByGuestTokenHash(Hashing.sha256Hex(owner.guestToken()));
        if (guest.isEmpty()) {
            return true;
        }
        Cart userCart = carts.findByUserId(owner.userId()).orElseGet(() -> createUserCart(owner.userId()));
        for (CartItem gi : items.findByCartIdOrderByCreatedAtAsc(guest.get().getId())) {
            Optional<CartItem> existing = items.findByCartIdAndVariantId(userCart.getId(), gi.getVariantId());
            if (existing.isPresent()) {
                existing.get().setQty(existing.get().getQty() + gi.getQty());
            } else if (items.countByCartId(userCart.getId()) < MAX_LINES) {
                items.save(new CartItem(userCart.getId(), gi.getVariantId(), gi.getQty()));
            }
        }
        carts.delete(guest.get());
        carts.flush();
        return true;
    }

    private Cart createUserCart(UUID userId) {
        try {
            return carts.saveAndFlush(Cart.forUser(userId));
        } catch (DataIntegrityViolationException race) {
            // two first-time requests at once: the other one created it
            return carts.findByUserId(userId).orElseThrow(() -> race);
        }
    }

    private void touch(Optional<Cart> cart) {
        cart.ifPresent(c -> c.extendGuestExpiry(clock.instant().plus(GUEST_CART_TTL)));
    }

    private CartView render(Cart cart) {
        List<CartItem> cartItems = items.findByCartIdOrderByCreatedAtAsc(cart.getId());
        Map<UUID, VariantInfo> info = variants.findAll(cartItems.stream().map(CartItem::getVariantId).toList());
        List<CartLine> lines = new ArrayList<>();
        BigDecimal subtotal = Money.ZERO;
        int count = 0;
        boolean problems = false;
        for (CartItem i : cartItems) {
            VariantInfo v = info.get(i.getVariantId());
            if (v == null) {
                continue;
            }
            LineProblem problem = null;
            if (!v.purchasable()) {
                problem = LineProblem.UNAVAILABLE;
            } else if (v.available() == 0) {
                problem = LineProblem.OUT_OF_STOCK;
            } else if (i.getQty() > v.available()) {
                problem = LineProblem.NOT_ENOUGH_STOCK;
            }
            BigDecimal lineTotal = Money.times(v.price(), i.getQty());
            if (problem == null) {
                subtotal = subtotal.add(lineTotal);
                count += i.getQty();
            } else {
                problems = true;
            }
            lines.add(new CartLine(v.variantId(), v.productId(), v.productName(), v.productSlug(), v.variantName(),
                    v.sku(), v.thumbUrl(), v.mrp(), v.price(), i.getQty(), lineTotal,
                    Math.min(CartItem.MAX_QTY, v.available()), problem));
        }
        return new CartView(lines, count, subtotal, problems);
    }

    private static CartView empty() {
        return new CartView(List.of(), 0, Money.ZERO, false);
    }

}
