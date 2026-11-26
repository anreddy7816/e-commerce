package com.foodstore.promotion.application;

import java.util.UUID;

/**
 * How many non-cancelled orders a customer (by account or phone) has placed — for first-order coupons.
 * Implemented by the order module in M4; until then the coupon service treats every customer as having no orders.
 */
public interface OrderHistoryPort {

    long countPlacedOrders(UUID userId, String phone);
}
