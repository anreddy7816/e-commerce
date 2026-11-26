package com.foodstore.promotion.application;

/** How a coupon discounts an order (mirrors the coupon type; part of the module's public API). */
public enum DiscountType {
    PERCENT,
    FLAT,
    FREE_SHIPPING
}
