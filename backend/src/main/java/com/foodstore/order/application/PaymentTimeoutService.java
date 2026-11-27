package com.foodstore.order.application;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Housekeeping for unpaid online orders (docs/03 §3–4). Not transactional itself: each order is handled in
 * its own transactions, so one failure never blocks the rest.
 */
@Service
public class PaymentTimeoutService {

    private static final Logger log = LoggerFactory.getLogger(PaymentTimeoutService.class);
    private static final int BATCH = 100;
    static final Duration RECONCILE_AFTER = Duration.ofMinutes(5);

    private final OrderService orders;
    private final OrderSupport support;

    public PaymentTimeoutService(OrderService orders, OrderSupport support) {
        this.orders = orders;
        this.support = support;
    }

    /**
     * Cancels unpaid orders whose payment window has closed, releasing their stock and coupon. Each order is
     * first checked with the payment provider: a payment that succeeded but whose webhook hasn't arrived
     * confirms the order instead. If the provider can't be reached the order is left alone until the next run.
     *
     * @return number of orders cancelled
     */
    public int expireOverdueOrders() {
        int cancelled = 0;
        List<UUID> overdue = orders.overduePendingOrders(BATCH);
        for (UUID id : overdue) {
            try {
                support.payments().reconcile(id);
            } catch (RuntimeException e) {
                log.warn("Payment provider check failed for overdue order {}; will retry: {}", id, e.getMessage());
                continue;
            }
            try {
                if (orders.expireIfOverdue(id)) {
                    cancelled++;
                }
            } catch (RuntimeException e) {
                log.error("Could not expire order {}", id, e);
            }
        }
        if (cancelled > 0) {
            log.info("Cancelled {} unpaid orders after their payment window", cancelled);
        }
        return cancelled;
    }

    /** Asks the provider about unpaid orders older than a few minutes, in case a webhook was missed. */
    public int reconcilePendingOrders() {
        int checked = 0;
        for (UUID id : orders.pendingOrdersOlderThan(RECONCILE_AFTER, BATCH)) {
            try {
                support.payments().reconcile(id);
                checked++;
            } catch (RuntimeException e) {
                log.warn("Payment reconciliation failed for order {}: {}", id, e.getMessage());
            }
        }
        return checked;
    }
}
