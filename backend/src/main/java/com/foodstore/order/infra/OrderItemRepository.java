package com.foodstore.order.infra;

import com.foodstore.order.domain.OrderItem;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderItemRepository extends JpaRepository<OrderItem, UUID> {

    List<OrderItem> findByOrderIdOrderByLineNoAsc(UUID orderId);

    List<OrderItem> findByOrderIdInOrderByLineNoAsc(Collection<UUID> orderIds);
}
