package com.foodstore.cart.domain;

import com.foodstore.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;

/** A variant and quantity in a cart. Prices are never stored here; they are always read live. */
@Entity
@Table(name = "cart_items")
public class CartItem extends BaseEntity {

    public static final int MAX_QTY = 20;

    @Column(name = "cart_id", nullable = false, updatable = false)
    private UUID cartId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private UUID variantId;

    @Column(nullable = false)
    private int qty;

    protected CartItem() {
    }

    public CartItem(UUID cartId, UUID variantId, int qty) {
        this.cartId = cartId;
        this.variantId = variantId;
        setQty(qty);
    }

    public void setQty(int qty) {
        this.qty = Math.max(1, Math.min(MAX_QTY, qty));
    }

    public UUID getCartId() {
        return cartId;
    }

    public UUID getVariantId() {
        return variantId;
    }

    public int getQty() {
        return qty;
    }
}
