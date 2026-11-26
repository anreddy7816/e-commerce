package com.foodstore.inventory.application;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Daily at 00:15 India time: expire batches whose best-before date has passed. */
@Component
@ConditionalOnProperty(prefix = "app.scheduling", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ExpiryJob {

    private final InventoryService inventory;

    public ExpiryJob(InventoryService inventory) {
        this.inventory = inventory;
    }

    @Scheduled(cron = "0 15 0 * * *", zone = "Asia/Kolkata")
    @SchedulerLock(name = "inventory-expiry", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    public void run() {
        inventory.expireBatches(inventory.today());
    }
}
