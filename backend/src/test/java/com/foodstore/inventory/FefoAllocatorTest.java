package com.foodstore.inventory;

import com.foodstore.inventory.application.FefoAllocator;
import com.foodstore.inventory.application.FefoAllocator.Allocation;
import com.foodstore.inventory.application.FefoAllocator.BatchStock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FefoAllocatorTest {

    private final UUID earliest = UUID.randomUUID();
    private final UUID middle = UUID.randomUUID();
    private final UUID latest = UUID.randomUUID();

    @Test
    void takesFromEarliestExpiringBatchFirst() {
        List<Allocation> a = FefoAllocator.allocate(List.of(new BatchStock(earliest, 5), new BatchStock(middle, 5)), 3);
        assertThat(a).containsExactly(new Allocation(earliest, 3));
    }

    @Test
    void spillsOverIntoLaterBatches() {
        List<Allocation> a = FefoAllocator.allocate(List.of(
                new BatchStock(earliest, 2), new BatchStock(middle, 0), new BatchStock(latest, 10)), 7);
        assertThat(a).containsExactly(new Allocation(earliest, 2), new Allocation(latest, 5));
    }

    @Test
    void returnsNothingWhenStockIsInsufficient() {
        assertThat(FefoAllocator.allocate(List.of(new BatchStock(earliest, 2), new BatchStock(latest, 3)), 6)).isEmpty();
        assertThat(FefoAllocator.allocate(List.of(), 1)).isEmpty();
    }

    @Test
    void exactQuantityUsesEverything() {
        assertThat(FefoAllocator.allocate(List.of(new BatchStock(earliest, 2), new BatchStock(latest, 3)), 5))
                .containsExactly(new Allocation(earliest, 2), new Allocation(latest, 3));
    }

    @Test
    void rejectsNonPositiveQuantity() {
        assertThatThrownBy(() -> FefoAllocator.allocate(List.of(), 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
