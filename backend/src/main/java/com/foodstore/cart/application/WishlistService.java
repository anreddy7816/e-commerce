package com.foodstore.cart.application;

import com.foodstore.cart.domain.Wishlist;
import com.foodstore.cart.domain.WishlistItem;
import com.foodstore.cart.infra.WishlistItemRepository;
import com.foodstore.cart.infra.WishlistRepository;
import com.foodstore.catalog.application.VariantLookup;
import com.foodstore.catalog.application.VariantLookup.ProductCardInfo;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Saved products of a signed-in customer. */
@Service
public class WishlistService {

    public static final int MAX_ITEMS = 100;

    private final WishlistRepository wishlists;
    private final WishlistItemRepository items;
    private final VariantLookup catalog;

    public WishlistService(WishlistRepository wishlists, WishlistItemRepository items, VariantLookup catalog) {
        this.wishlists = wishlists;
        this.items = items;
        this.catalog = catalog;
    }

    /** {@code available=false} when the product was unpublished after being saved. */
    public record WishlistEntry(UUID productId, String name, String slug, String thumbUrl, BigDecimal priceFrom,
                                BigDecimal mrpFrom, boolean inStock, boolean available) {
    }

    @Transactional(readOnly = true)
    public List<WishlistEntry> list(UUID userId) {
        return wishlists.findByUserId(userId).map(w -> {
            List<WishlistItem> saved = items.findByWishlistIdOrderByCreatedAtDesc(w.getId());
            Map<UUID, ProductCardInfo> cards = catalog.productCards(saved.stream().map(WishlistItem::getProductId).toList());
            return saved.stream().map(i -> cards.get(i.getProductId())).filter(Objects::nonNull)
                    .map(c -> new WishlistEntry(c.productId(), c.name(), c.slug(), c.thumbUrl(), c.priceFrom(),
                            c.mrpFrom(), c.inStock(), c.published()))
                    .toList();
        }).orElse(List.of());
    }

    @Transactional
    public List<WishlistEntry> add(UUID userId, UUID productId) {
        ProductCardInfo card = catalog.productCards(List.of(productId)).get(productId);
        if (card == null || !card.published()) {
            throw new ApiException(ErrorCode.PRODUCT_UNAVAILABLE, "This product is not available");
        }
        Wishlist w = wishlists.findByUserId(userId).orElseGet(() -> wishlists.saveAndFlush(new Wishlist(userId)));
        if (items.findByWishlistIdAndProductId(w.getId(), productId).isEmpty()) {
            if (items.countByWishlistId(w.getId()) >= MAX_ITEMS) {
                throw new ApiException(ErrorCode.LIMIT_EXCEEDED, "You can save up to " + MAX_ITEMS + " products");
            }
            items.saveAndFlush(new WishlistItem(w.getId(), productId));
        }
        return list(userId);
    }

    @Transactional
    public List<WishlistEntry> remove(UUID userId, UUID productId) {
        wishlists.findByUserId(userId)
                .flatMap(w -> items.findByWishlistIdAndProductId(w.getId(), productId))
                .ifPresent(items::delete);
        items.flush();
        return list(userId);
    }
}
