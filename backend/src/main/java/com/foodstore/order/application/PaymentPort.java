package com.foodstore.order.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What the order module needs from the payment module. Implemented by {@code payment.application}; looked up
 * lazily because the payment module also calls the order module (capture → confirm order).
 */
public interface PaymentPort {

    /**
     * Asks the payment provider about every attempt for this order and applies what it reports (exactly as a
     * webhook would). Does nothing if the order has no attempts. Throws if the provider can't be reached, so
     * callers never act on a guess (e.g. never cancel an order whose payment may have succeeded).
     */
    void reconcile(UUID orderId);

    /** Creates an APPROVED refund for money received; joins the caller's transaction. */
    void requestRefund(UUID orderId, UUID paymentId, BigDecimal amount, RefundType type, String reason);

    List<PaymentSummary> payments(UUID orderId);

    List<RefundSummary> refunds(UUID orderId);

    enum RefundType { CANCELLATION, DUPLICATE_PAYMENT, LATE_PAYMENT }

    record PaymentSummary(UUID id, String provider, String providerPaymentId, BigDecimal amount, String status,
                          String method, String failureReason, Instant createdAt, Instant capturedAt) {
    }

    record RefundSummary(UUID id, String refundNumber, String type, BigDecimal amount, String status,
                         String reason, Instant createdAt, Instant completedAt) {
    }
}
