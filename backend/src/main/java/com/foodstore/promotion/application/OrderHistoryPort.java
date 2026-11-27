package com.foodstore.promotion.application;

import java.util.UUID;

/**
 * How many non-cancelled orders a customer (by account or phone) has placed — for first-order coupons.
 * Implemented by the order module ({@code OrderHistoryAdapter}).
 */
public interface OrderHistoryPort {

    long countPlacedOrders(UUID userId, String phone);
}
