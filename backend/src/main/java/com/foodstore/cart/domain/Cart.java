package com.foodstore.cart.domain;

import com.foodstore.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A shopping cart owned by a signed-in customer or by a guest (identified by the hash of a random token kept
 * in an HttpOnly cookie). Carts never hold stock; stock is reserved when the order is placed (ADR-14).
 */
@Entity
@Table(name = "carts")
public class Cart extends BaseEntity {

    @Column(name = "user_id", updatable = false)
    private UUID userId;

    @Column(name = "guest_token_hash", updatable = false)
    private String guestTokenHash;

    @Column(name = "expires_at")
    private Instant expiresAt;

    protected Cart() {
    }

    public static Cart forUser(UUID userId) {
        Cart c = new Cart();
        c.userId = userId;
        return c;
    }

    public static Cart forGuest(String tokenHash, Instant expiresAt) {
        Cart c = new Cart();
        c.guestTokenHash = tokenHash;
        c.expiresAt = expiresAt;
        return c;
    }

    public void extendGuestExpiry(Instant expiresAt) {
        if (guestTokenHash != null) {
            this.expiresAt = expiresAt;
        }
    }

    public UUID getUserId() {
        return userId;
    }

    public String getGuestTokenHash() {
        return guestTokenHash;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
