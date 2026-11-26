package com.foodstore.cart.domain;

import com.foodstore.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "wishlist_items")
public class WishlistItem extends BaseEntity {

    @Column(name = "wishlist_id", nullable = false, updatable = false)
    private UUID wishlistId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    protected WishlistItem() {
    }

    public WishlistItem(UUID wishlistId, UUID productId) {
        this.wishlistId = wishlistId;
        this.productId = productId;
    }

    public UUID getWishlistId() {
        return wishlistId;
    }

    public UUID getProductId() {
        return productId;
    }
}
