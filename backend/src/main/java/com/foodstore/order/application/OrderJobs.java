package com.foodstore.order.application;

import com.foodstore.common.idempotency.IdempotencyService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Scheduled order housekeeping (ShedLock keeps each job single-run across instances). */
@Component
@ConditionalOnProperty(prefix = "app.scheduling", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OrderJobs {

    private final PaymentTimeoutService timeouts;
    private final IdempotencyService idempotency;

    public OrderJobs(PaymentTimeoutService timeouts, IdempotencyService idempotency) {
        this.timeouts = timeouts;
        this.idempotency = idempotency;
    }

    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT30S")
    @SchedulerLock(name = "order-payment-expiry", lockAtMostFor = "PT10M")
    public void expireUnpaidOrders() {
        timeouts.expireOverdueOrders();
    }

    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT2M")
    @SchedulerLock(name = "payment-reconciliation", lockAtMostFor = "PT15M")
    public void reconcilePayments() {
        timeouts.reconcilePendingOrders();
    }

    @Scheduled(cron = "0 30 3 * * *", zone = "Asia/Kolkata")
    @SchedulerLock(name = "idempotency-cleanup", lockAtMostFor = "PT30M")
    public void cleanIdempotencyKeys() {
        idempotency.deleteExpired();
    }
}
