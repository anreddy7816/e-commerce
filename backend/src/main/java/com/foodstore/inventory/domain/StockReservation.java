package com.foodstore.inventory.domain;

import com.foodstore.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Units of one batch held for one order line. See docs/03 §3 for the lifecycle. */
@Entity
@Table(name = "stock_reservations")
public class StockReservation extends BaseEntity {

    /**
     * ACTIVE (held, not yet sold) → COMMITTED (sold) → RETURNED (order cancelled before dispatch), or
     * ACTIVE → RELEASED (cancelled) / EXPIRED (payment timed out).
     */
    public enum Status { ACTIVE, COMMITTED, RELEASED, EXPIRED, RETURNED }

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(name = "order_item_id", nullable = false, updatable = false)
    private UUID orderItemId;

    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private UUID variantId;

    @Column(nullable = false, updatable = false)
    private int qty;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.ACTIVE;

    @Column(name = "expires_at")
    private Instant expiresAt;

    protected StockReservation() {
    }

    public StockReservation(UUID orderId, UUID orderItemId, UUID batchId, UUID variantId, int qty, Instant expiresAt) {
        this.orderId = orderId;
        this.orderItemId = orderItemId;
        this.batchId = batchId;
        this.variantId = variantId;
        this.qty = qty;
        this.expiresAt = expiresAt;
    }

    public void moveTo(Status next) {
        boolean ok = switch (status) {
            case ACTIVE -> next == Status.COMMITTED || next == Status.RELEASED || next == Status.EXPIRED;
            case COMMITTED -> next == Status.RETURNED;
            default -> false;
        };
        if (!ok) {
            throw new IllegalStateException("Reservation " + getId() + ": " + status + " → " + next);
        }
        status = next;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public UUID getOrderItemId() {
        return orderItemId;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public UUID getVariantId() {
        return variantId;
    }

    public int getQty() {
        return qty;
    }

    public Status getStatus() {
        return status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
