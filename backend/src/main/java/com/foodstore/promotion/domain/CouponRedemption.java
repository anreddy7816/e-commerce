package com.foodstore.promotion.domain;

import com.foodstore.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

/** One use of a coupon by one order: RESERVED at placement, CONFIRMED when paid (or COD), RELEASED on cancel. */
@Entity
@Table(name = "coupon_redemptions")
public class CouponRedemption extends BaseEntity {

    public enum Status { RESERVED, CONFIRMED, RELEASED }

    @Column(name = "coupon_id", nullable = false)
    private UUID couponId;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "user_id")
    private UUID userId;

    private String phone;

    @Column(name = "discount_amount", nullable = false)
    private BigDecimal discountAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.RESERVED;

    protected CouponRedemption() {
    }

    public CouponRedemption(UUID couponId, UUID orderId, UUID userId, String phone, BigDecimal discountAmount) {
        this.couponId = couponId;
        this.orderId = orderId;
        this.userId = userId;
        this.phone = phone;
        this.discountAmount = discountAmount;
    }

    public UUID getCouponId() {
        return couponId;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getPhone() {
        return phone;
    }

    public BigDecimal getDiscountAmount() {
        return discountAmount;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }
}
