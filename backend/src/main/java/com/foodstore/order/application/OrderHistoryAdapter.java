package com.foodstore.order.application;

import com.foodstore.order.infra.OrderRepository;
import com.foodstore.promotion.application.OrderHistoryPort;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** First-order coupons: counts a customer's non-cancelled orders, by account or by phone number. */
@Component
class OrderHistoryAdapter implements OrderHistoryPort {

    private final OrderRepository orders;

    OrderHistoryAdapter(OrderRepository orders) {
        this.orders = orders;
    }

    @Override
    @Transactional(readOnly = true)
    public long countPlacedOrders(UUID userId, String phone) {
        return orders.countPlaced(userId, phone);
    }
}
