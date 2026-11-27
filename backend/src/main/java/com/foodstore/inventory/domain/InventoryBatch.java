package com.foodstore.inventory.domain;

import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Stock of one variant from one production batch. Quantities are counted in variant units (packs).
 * Invariant (also a DB check): {@code 0 <= qtyReserved <= qtyOnHand}.
 */
@Entity
@Table(name = "inventory_batches")
public class InventoryBatch extends BaseEntity {

    public enum Status { ACTIVE, QUARANTINED, DEPLETED, EXPIRED }

    @Column(name = "variant_id", nullable = false, updatable = false)
    private UUID variantId;

    @Column(name = "batch_code", nullable = false, updatable = false)
    private String batchCode;

    @Column(name = "manufactured_on")
    private LocalDate manufacturedOn;

    @Column(name = "best_before")
    private LocalDate bestBefore;

    @Column(name = "received_on", nullable = false)
    private LocalDate receivedOn;

    @Column(name = "cost_price")
    private BigDecimal costPrice;

    @Column(name = "qty_received", nullable = false, updatable = false)
    private int qtyReceived;

    @Column(name = "qty_on_hand", nullable = false)
    private int qtyOnHand;

    @Column(name = "qty_reserved", nullable = false)
    private int qtyReserved;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.ACTIVE;

    protected InventoryBatch() {
    }

    public InventoryBatch(UUID variantId, String batchCode, LocalDate manufacturedOn, LocalDate bestBefore,
                          LocalDate receivedOn, BigDecimal costPrice, int qtyReceived) {
        this.variantId = variantId;
        this.batchCode = batchCode;
        this.manufacturedOn = manufacturedOn;
        this.bestBefore = bestBefore;
        this.receivedOn = receivedOn;
        this.costPrice = costPrice;
        this.qtyReceived = qtyReceived;
        this.qtyOnHand = qtyReceived;
    }

    /** Changes on-hand quantity (positive or negative). Never below what is reserved for orders. */
    public void adjustOnHand(int delta) {
        if (status == Status.EXPIRED && delta > 0) {
            throw new ApiException(ErrorCode.INVALID_STATE_TRANSITION, "Stock can't be added to an expired batch");
        }
        int next = qtyOnHand + delta;
        if (next < 0) {
            throw new ApiException(ErrorCode.INSUFFICIENT_STOCK,
                    "Only " + qtyOnHand + " units on hand in batch " + batchCode);
        }
        if (next < qtyReserved) {
            throw new ApiException(ErrorCode.INSUFFICIENT_STOCK,
                    qtyReserved + " units of batch " + batchCode + " are reserved for orders");
        }
        qtyOnHand = next;
        if (qtyOnHand == 0 && status == Status.ACTIVE) {
            status = Status.DEPLETED;
        } else if (qtyOnHand > 0 && status == Status.DEPLETED) {
            status = Status.ACTIVE;
        }
    }

    public void quarantine() {
        if (status != Status.ACTIVE && status != Status.DEPLETED) {
            throw new ApiException(ErrorCode.INVALID_STATE_TRANSITION, "Only active batches can be quarantined");
        }
        if (qtyReserved > 0) {
            throw new ApiException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Batch has units reserved for orders; resolve those orders first");
        }
        status = Status.QUARANTINED;
    }

    public void releaseQuarantine(LocalDate today) {
        if (status != Status.QUARANTINED) {
            throw new ApiException(ErrorCode.INVALID_STATE_TRANSITION, "Batch is not quarantined");
        }
        if (isPastBestBefore(today)) {
            throw new ApiException(ErrorCode.INVALID_STATE_TRANSITION, "Batch is past its best-before date");
        }
        status = qtyOnHand == 0 ? Status.DEPLETED : Status.ACTIVE;
    }

    /** Marks the batch expired and writes off every unit not reserved. Returns the units written off. */
    public int expire() {
        int writeOff = qtyOnHand - qtyReserved;
        qtyOnHand -= writeOff;
        status = Status.EXPIRED;
        return writeOff;
    }

    // ------------------------------------------------------------------ order reservations (row-locked by caller)

    /** Holds {@code qty} unreserved units for an order. */
    public void reserve(int qty) {
        if (qty <= 0 || qty > available() || status != Status.ACTIVE) {
            throw new IllegalStateException("Cannot reserve " + qty + " from batch " + batchCode);
        }
        qtyReserved += qty;
    }

    /** Gives reserved units back to sellable stock (order cancelled or payment timed out). */
    public void releaseReserved(int qty) {
        if (qty <= 0 || qty > qtyReserved) {
            throw new IllegalStateException("Cannot release " + qty + " reserved units of batch " + batchCode);
        }
        qtyReserved -= qty;
        if (status == Status.EXPIRED && qtyOnHand > 0) {
            // reserved units survived the expiry write-off; now that nobody holds them, they're written off too
            qtyOnHand -= qty;
        }
    }

    /** The order is confirmed: reserved units leave stock. */
    public void commitReserved(int qty) {
        if (qty <= 0 || qty > qtyReserved) {
            throw new IllegalStateException("Cannot commit " + qty + " reserved units of batch " + batchCode);
        }
        qtyReserved -= qty;
        qtyOnHand -= qty;
        if (qtyOnHand == 0 && status == Status.ACTIVE) {
            status = Status.DEPLETED;
        }
    }

    /**
     * Units of a confirmed order come back (cancelled before dispatch). Returns false when the batch has
     * expired meanwhile: the caller then records a write-off instead of adding sellable stock.
     */
    public boolean returnUnits(int qty) {
        if (qty <= 0) {
            throw new IllegalStateException("Return quantity must be positive");
        }
        if (status == Status.EXPIRED) {
            return false;
        }
        qtyOnHand += qty;
        if (status == Status.DEPLETED) {
            status = Status.ACTIVE;
        }
        return true;
    }

    public boolean isPastBestBefore(LocalDate today) {
        return bestBefore != null && bestBefore.isBefore(today);
    }

    public int available() {
        return qtyOnHand - qtyReserved;
    }

    public Map<String, Object> auditSnapshot() {
        Map<String, Object> m = new HashMap<>();
        m.put("batchCode", batchCode);
        m.put("variantId", variantId.toString());
        m.put("qtyOnHand", qtyOnHand);
        m.put("qtyReserved", qtyReserved);
        m.put("status", status.name());
        m.put("bestBefore", bestBefore == null ? null : bestBefore.toString());
        return m;
    }

    public UUID getVariantId() {
        return variantId;
    }

    public String getBatchCode() {
        return batchCode;
    }

    public LocalDate getManufacturedOn() {
        return manufacturedOn;
    }

    public LocalDate getBestBefore() {
        return bestBefore;
    }

    public LocalDate getReceivedOn() {
        return receivedOn;
    }

    public BigDecimal getCostPrice() {
        return costPrice;
    }

    public int getQtyReceived() {
        return qtyReceived;
    }

    public int getQtyOnHand() {
        return qtyOnHand;
    }

    public int getQtyReserved() {
        return qtyReserved;
    }

    public Status getStatus() {
        return status;
    }
}
