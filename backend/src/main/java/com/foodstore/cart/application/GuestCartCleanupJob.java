package com.foodstore.cart.application;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Daily at 03:30 India time: delete guest carts untouched for 30 days. */
@Component
@ConditionalOnProperty(prefix = "app.scheduling", name = "enabled", havingValue = "true", matchIfMissing = true)
public class GuestCartCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(GuestCartCleanupJob.class);

    private final CartService carts;

    public GuestCartCleanupJob(CartService carts) {
        this.carts = carts;
    }

    @Scheduled(cron = "0 30 3 * * *", zone = "Asia/Kolkata")
    @SchedulerLock(name = "guest-cart-cleanup", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    public void run() {
        int deleted = carts.deleteExpiredGuestCarts();
        if (deleted > 0) {
            log.info("Deleted {} expired guest carts", deleted);
        }
    }
}
