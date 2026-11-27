package com.foodstore.cart.infra;

import com.foodstore.cart.domain.CartItem;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface CartItemRepository extends JpaRepository<CartItem, UUID> {

    List<CartItem> findByCartIdOrderByCreatedAtAsc(UUID cartId);

    Optional<CartItem> findByCartIdAndVariantId(UUID cartId, UUID variantId);

    long countByCartId(UUID cartId);

    @Modifying
    @Query("delete from CartItem i where i.cartId = :cartId")
    int deleteAllInCart(UUID cartId);

    @Modifying
    @Query("delete from CartItem i where i.cartId = :cartId and i.variantId in :variantIds")
    int deleteVariants(UUID cartId, java.util.Collection<UUID> variantIds);
}
