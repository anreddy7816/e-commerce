package com.foodstore.payment.domain;

import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Money going back to a customer. In M4 refunds are created APPROVED automatically (cancelled paid orders,
 * duplicate or late payments) and completed manually by an admin who records the bank/UPI/Razorpay
 * reference. Sending them through the Razorpay refunds API is Phase 2.
 */
@Entity
@Table(name = "refunds")
public class Refund extends BaseEntity {

    public enum Type { CANCELLATION, DUPLICATE_PAYMENT, LATE_PAYMENT, RETURN, GOODWILL }

    public enum Status { REQUESTED, APPROVED, PROCESSING, COMPLETED, FAILED, REJECTED }

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(name = "payment_id", updatable = false)
    private UUID paymentId;

    @Column(name = "refund_number", nullable = false, updatable = false)
    private String refundNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Type type;

    @Column(nullable = false, updatable = false)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false)
    private String currency = "INR";

    @Column(nullable = false)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Column(name = "provider_refund_id")
    private String providerRefundId;

    @Column(name = "manual_reference")
    private String manualReference;

    @Column(name = "requested_by")
    private UUID requestedBy;

    @Column(name = "completed_by")
    private UUID completedBy;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected Refund() {
    }

    public static Refund approved(String refundNumber, UUID orderId, UUID paymentId, Type type, BigDecimal amount,
                                  String reason, UUID requestedBy) {
        Refund r = new Refund();
        r.refundNumber = refundNumber;
        r.orderId = orderId;
        r.paymentId = paymentId;
        r.type = type;
        r.amount = amount;
        r.reason = reason;
        r.requestedBy = requestedBy;
        r.status = Status.APPROVED;
        return r;
    }

    /** An admin confirms the money was sent back (manual bank/UPI transfer or a refund made in the Razorpay dashboard). */
    public void completeManually(String reference, UUID by, Instant now) {
        if (status != Status.APPROVED && status != Status.PROCESSING && status != Status.FAILED) {
            throw new ApiException(ErrorCode.INVALID_STATE_TRANSITION, "Refund " + refundNumber + " is " + status);
        }
        status = Status.COMPLETED;
        manualReference = reference;
        completedBy = by;
        completedAt = now;
    }

    public Map<String, Object> auditSnapshot() {
        Map<String, Object> m = new HashMap<>();
        m.put("refundNumber", refundNumber);
        m.put("status", status.name());
        m.put("amount", amount.toPlainString());
        m.put("manualReference", manualReference);
        return m;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public String getRefundNumber() {
        return refundNumber;
    }

    public Type getType() {
        return type;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getReason() {
        return reason;
    }

    public Status getStatus() {
        return status;
    }

    public String getManualReference() {
        return manualReference;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}
