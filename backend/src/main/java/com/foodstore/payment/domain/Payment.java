package com.foodstore.payment.domain;

import com.foodstore.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One online payment attempt. Statuses only move forward (docs/03 §1.2): a late {@code authorized} after
 * {@code captured} changes nothing. A capture always wins, even after a failure, because the provider can
 * report a failed attempt that later succeeds (e.g. UPI retries). No card data is ever stored.
 */
@Entity
@Table(name = "payments")
public class Payment extends BaseEntity {

    public enum Status { CREATED, AUTHORIZED, CAPTURED, FAILED }

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(nullable = false, updatable = false)
    private String provider;

    @Column(name = "provider_order_id", nullable = false, updatable = false)
    private String providerOrderId;

    @Column(name = "provider_payment_id")
    private String providerPaymentId;

    @Column(nullable = false, updatable = false)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false)
    private String currency = "INR";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.CREATED;

    private String method;

    @Column(name = "failure_code")
    private String failureCode;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(name = "authorized_at")
    private Instant authorizedAt;

    @Column(name = "captured_at")
    private Instant capturedAt;

    @Column(name = "failed_at")
    private Instant failedAt;

    protected Payment() {
    }

    public Payment(UUID orderId, String provider, String providerOrderId, BigDecimal amount) {
        this.orderId = orderId;
        this.provider = provider;
        this.providerOrderId = providerOrderId;
        this.amount = amount;
    }

    /** A further attempt on the same provider order (the customer retried inside Checkout). */
    public Payment newAttempt() {
        return new Payment(orderId, provider, providerOrderId, amount);
    }

    public void attach(String providerPaymentId, String method) {
        if (this.providerPaymentId == null) {
            this.providerPaymentId = providerPaymentId;
        }
        if (method != null) {
            this.method = method.length() > 20 ? method.substring(0, 20) : method;
        }
    }

    /** @return true if the status changed */
    public boolean authorize(Instant now) {
        if (status != Status.CREATED) {
            return false;
        }
        status = Status.AUTHORIZED;
        authorizedAt = now;
        return true;
    }

    /** @return true if the status changed */
    public boolean capture(Instant now) {
        if (status == Status.CAPTURED) {
            return false;
        }
        status = Status.CAPTURED;
        capturedAt = now;
        failureCode = null;
        failureReason = null;
        return true;
    }

    /** @return true if the status changed */
    public boolean fail(String code, String reason, Instant now) {
        if (status == Status.CAPTURED || status == Status.FAILED) {
            return false;
        }
        status = Status.FAILED;
        failedAt = now;
        failureCode = truncate(code, 100);
        failureReason = truncate(reason, 500);
        return true;
    }

    /** Captured money that could not be applied to the order (e.g. wrong amount). */
    public void flag(String reason) {
        failureReason = truncate(reason, 500);
    }

    private static String truncate(String s, int max) {
        return s == null ? null : s.length() > max ? s.substring(0, max) : s;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public String getProvider() {
        return provider;
    }

    public String getProviderOrderId() {
        return providerOrderId;
    }

    public String getProviderPaymentId() {
        return providerPaymentId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public Status getStatus() {
        return status;
    }

    public String getMethod() {
        return method;
    }

    public String getFailureCode() {
        return failureCode;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getCapturedAt() {
        return capturedAt;
    }
}
