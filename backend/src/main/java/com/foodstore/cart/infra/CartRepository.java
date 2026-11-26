package com.foodstore.cart.infra;

import com.foodstore.cart.domain.Cart;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface CartRepository extends JpaRepository<Cart, UUID> {

    Optional<Cart> findByUserId(UUID userId);

    Optional<Cart> findByGuestTokenHash(String guestTokenHash);

    /** Removes abandoned guest carts (their items cascade in the database). */
    @Modifying
    @Query(value = "DELETE FROM carts WHERE guest_token_hash IS NOT NULL AND expires_at < :now", nativeQuery = true)
    int deleteExpiredGuestCarts(Instant now);
}
