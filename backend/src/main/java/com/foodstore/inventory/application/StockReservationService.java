package com.foodstore.inventory.application;

import com.foodstore.inventory.application.FefoAllocator.Allocation;
import com.foodstore.inventory.application.FefoAllocator.BatchStock;
import com.foodstore.inventory.domain.InventoryBatch;
import com.foodstore.inventory.domain.InventoryMovement;
import com.foodstore.inventory.domain.StockReservation;
import com.foodstore.inventory.infra.InventoryBatchRepository;
import com.foodstore.inventory.infra.InventoryMovementRepository;
import com.foodstore.inventory.infra.StockReservationRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Order stock reservations (docs/03 §3), the inventory module's API for the order module.
 * <p>
 * Every method joins the caller's transaction and row-locks the batches it touches. Variants are always
 * locked in ascending id order and batches in FEFO order, so concurrent checkouts serialise on the same
 * stock without deadlocking. {@link #reserve} reports shortages instead of throwing, so the caller decides
 * whether that is an error (placing an order) or a branch (re-reserving for a late payment) without the
 * transaction being marked rollback-only.
 */
@Service
public class StockReservationService {

    private static final String REF_ORDER = "ORDER";

    private final InventoryBatchRepository batches;
    private final InventoryMovementRepository movements;
    private final StockReservationRepository reservations;
    private final InventoryService inventory;

    public StockReservationService(InventoryBatchRepository batches, InventoryMovementRepository movements,
                                   StockReservationRepository reservations, InventoryService inventory) {
        this.batches = batches;
        this.movements = movements;
        this.reservations = reservations;
        this.inventory = inventory;
    }

    /** One order line to reserve. Lines must have distinct variants. */
    public record ReserveLine(UUID orderItemId, UUID variantId, int qty) {
    }

    public record Shortage(UUID variantId, int requested, int available) {
    }

    /**
     * Reserves every line FEFO from sellable batches (ACTIVE, at least the minimum shelf life left), all or
     * nothing. Returns the shortages; when the list is non-empty nothing was reserved.
     *
     * @param expiresAt when an unpaid reservation lapses; {@code null} for reservations committed right away
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Shortage> reserve(UUID orderId, List<ReserveLine> lines, Instant expiresAt) {
        List<ReserveLine> sorted = lines.stream().sorted(Comparator.comparing(ReserveLine::variantId)).toList();
        var minBestBefore = inventory.sellableFrom(inventory.today());

        Map<ReserveLine, List<InventoryBatch>> locked = new LinkedHashMap<>();
        Map<ReserveLine, List<Allocation>> plan = new LinkedHashMap<>();
        List<Shortage> shortages = new ArrayList<>();
        for (ReserveLine line : sorted) {
            List<InventoryBatch> candidates = batches.findSellableForUpdate(line.variantId(), minBestBefore);
            locked.put(line, candidates);
            List<Allocation> allocation = FefoAllocator.allocate(
                    candidates.stream().map(b -> new BatchStock(b.getId(), b.available())).toList(), line.qty());
            if (allocation.isEmpty()) {
                shortages.add(new Shortage(line.variantId(), line.qty(),
                        candidates.stream().mapToInt(InventoryBatch::available).sum()));
            }
            plan.put(line, allocation);
        }
        if (!shortages.isEmpty()) {
            return shortages;
        }
        for (var e : plan.entrySet()) {
            ReserveLine line = e.getKey();
            Map<UUID, InventoryBatch> byId = locked.get(line).stream()
                    .collect(Collectors.toMap(InventoryBatch::getId, Function.identity()));
            for (Allocation a : e.getValue()) {
                InventoryBatch batch = byId.get(a.batchId());
                batch.reserve(a.qty());
                reservations.save(new StockReservation(orderId, line.orderItemId(), batch.getId(),
                        line.variantId(), a.qty(), expiresAt));
                movements.save(movement(batch, InventoryMovement.Type.RESERVE, 0, a.qty(), null, orderId));
            }
        }
        return List.of();
    }

    /** Sale confirmed (COD placed or payment captured): reserved units leave stock. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int commit(UUID orderId) {
        List<StockReservation> active = reservations.findByOrderIdAndStatus(orderId, StockReservation.Status.ACTIVE);
        Map<UUID, InventoryBatch> locked = lock(active);
        for (StockReservation r : active) {
            InventoryBatch batch = locked.get(r.getBatchId());
            batch.commitReserved(r.getQty());
            r.moveTo(StockReservation.Status.COMMITTED);
            movements.save(movement(batch, InventoryMovement.Type.COMMIT_SALE, -r.getQty(), -r.getQty(), null,
                    orderId));
        }
        return active.size();
    }

    /**
     * Unpaid order cancelled ({@code expired = false}) or timed out ({@code expired = true}): reserved units
     * become sellable again. Units of a batch that expired meanwhile are written off instead.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int release(UUID orderId, boolean expired) {
        List<StockReservation> active = reservations.findByOrderIdAndStatus(orderId, StockReservation.Status.ACTIVE);
        Map<UUID, InventoryBatch> locked = lock(active);
        for (StockReservation r : active) {
            InventoryBatch batch = locked.get(r.getBatchId());
            boolean batchExpired = batch.getStatus() == InventoryBatch.Status.EXPIRED;
            batch.releaseReserved(r.getQty());
            r.moveTo(expired ? StockReservation.Status.EXPIRED : StockReservation.Status.RELEASED);
            movements.save(batchExpired
                    ? movement(batch, InventoryMovement.Type.WRITE_OFF_EXPIRED, -r.getQty(), -r.getQty(),
                    "Released from an order after the batch expired", orderId)
                    : movement(batch, InventoryMovement.Type.RELEASE, 0, -r.getQty(),
                    expired ? "Payment timed out" : "Order cancelled", orderId));
        }
        return active.size();
    }

    /** Confirmed order cancelled before dispatch: sold units go back to the batches they came from. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int returnCommitted(UUID orderId) {
        List<StockReservation> committed = reservations.findByOrderIdAndStatus(orderId,
                StockReservation.Status.COMMITTED);
        Map<UUID, InventoryBatch> locked = lock(committed);
        for (StockReservation r : committed) {
            InventoryBatch batch = locked.get(r.getBatchId());
            r.moveTo(StockReservation.Status.RETURNED);
            if (batch.returnUnits(r.getQty())) {
                movements.save(movement(batch, InventoryMovement.Type.RETURN, r.getQty(), 0, "Order cancelled",
                        orderId));
            } else {
                // the units are back in the store but the batch has expired: record the return and write-off
                movements.save(movement(batch, InventoryMovement.Type.WRITE_OFF_EXPIRED, 0, 0,
                        "Returned from a cancelled order after the batch expired (" + r.getQty() + " units)",
                        orderId));
            }
        }
        return committed.size();
    }

    public record ReservationView(UUID batchId, UUID variantId, UUID orderItemId, int qty, String status,
                                  Instant expiresAt) {
    }

    @Transactional(readOnly = true)
    public List<ReservationView> ofOrder(UUID orderId) {
        return reservations.findByOrderIdOrderByCreatedAtAsc(orderId).stream()
                .map(r -> new ReservationView(r.getBatchId(), r.getVariantId(), r.getOrderItemId(), r.getQty(),
                        r.getStatus().name(), r.getExpiresAt()))
                .toList();
    }

    private Map<UUID, InventoryBatch> lock(List<StockReservation> rs) {
        if (rs.isEmpty()) {
            return Map.of();
        }
        return batches.findAllByIdForUpdate(rs.stream().map(StockReservation::getBatchId).distinct().toList())
                .stream().collect(Collectors.toMap(InventoryBatch::getId, Function.identity()));
    }

    private static InventoryMovement movement(InventoryBatch batch, InventoryMovement.Type type, int qtyDelta,
                                              int reservedDelta, String reason, UUID orderId) {
        return new InventoryMovement(batch, type, qtyDelta, reservedDelta, reason, REF_ORDER, orderId.toString(),
                null);
    }
}
