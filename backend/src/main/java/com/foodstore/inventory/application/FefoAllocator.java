package com.foodstore.inventory.application;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * First-expiring-first-out allocation: takes units from batches in the order given (already sorted by
 * best-before, see {@code InventoryBatchRepository#findSellableForUpdate}) until the quantity is covered.
 * Pure function so the rule is unit-tested separately from locking and persistence (used by M4 reservations).
 */
public final class FefoAllocator {

    public record BatchStock(UUID batchId, int available) {
    }

    public record Allocation(UUID batchId, int qty) {
    }

    private FefoAllocator() {
    }

    /**
     * @return allocations covering exactly {@code qty}, or an empty list when total stock is insufficient
     */
    public static List<Allocation> allocate(List<BatchStock> batchesInFefoOrder, int qty) {
        if (qty <= 0) {
            throw new IllegalArgumentException("qty must be positive");
        }
        List<Allocation> result = new ArrayList<>();
        int remaining = qty;
        for (BatchStock b : batchesInFefoOrder) {
            if (remaining == 0) {
                break;
            }
            int take = Math.min(remaining, Math.max(0, b.available()));
            if (take > 0) {
                result.add(new Allocation(b.batchId(), take));
                remaining -= take;
            }
        }
        return remaining == 0 ? result : List.of();
    }
}
