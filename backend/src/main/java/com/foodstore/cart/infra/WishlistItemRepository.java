package com.foodstore.cart.infra;

import com.foodstore.cart.domain.WishlistItem;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WishlistItemRepository extends JpaRepository<WishlistItem, UUID> {

    List<WishlistItem> findByWishlistIdOrderByCreatedAtDesc(UUID wishlistId);

    Optional<WishlistItem> findByWishlistIdAndProductId(UUID wishlistId, UUID productId);

    long countByWishlistId(UUID wishlistId);
}
