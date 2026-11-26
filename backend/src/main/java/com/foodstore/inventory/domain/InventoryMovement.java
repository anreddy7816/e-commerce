package com.foodstore.inventory.domain;

import com.foodstore.common.persistence.Uuids;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** Append-only stock ledger entry. Every change to a batch's quantities or status writes one. */
@Entity
@Immutable
@Table(name = "inventory_movements")
public class InventoryMovement {

    public enum Type {
        RECEIPT, RESERVE, RELEASE, COMMIT_SALE, RETURN, ADJUSTMENT, DAMAGE, WRITE_OFF_EXPIRED,
        QUARANTINE, RELEASE_QUARANTINE
    }

    @Id
    private UUID id = Uuids.v7();

    @Column(name = "batch_id", nullable = false)
    private UUID batchId;

    @Column(name = "variant_id", nullable = false)
    private UUID variantId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Type type;

    @Column(name = "qty_delta", nullable = false)
    private int qtyDelta;

    @Column(name = "reserved_delta", nullable = false)
    private int reservedDelta;

    @Column(name = "qty_after", nullable = false)
    private int qtyAfter;

    private String reason;

    @Column(name = "reference_type")
    private String referenceType;

    @Column(name = "reference_id")
    private String referenceId;

    @Column(name = "actor_id")
    private UUID actorId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected InventoryMovement() {
    }

    public InventoryMovement(InventoryBatch batch, Type type, int qtyDelta, int reservedDelta, String reason,
                             String referenceType, String referenceId, UUID actorId) {
        this.batchId = batch.getId();
        this.variantId = batch.getVariantId();
        this.type = type;
        this.qtyDelta = qtyDelta;
        this.reservedDelta = reservedDelta;
        this.qtyAfter = batch.getQtyOnHand();
        this.reason = reason;
        this.referenceType = referenceType;
        this.referenceId = referenceId;
        this.actorId = actorId;
    }

    public UUID getId() {
        return id;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public UUID getVariantId() {
        return variantId;
    }

    public Type getType() {
        return type;
    }

    public int getQtyDelta() {
        return qtyDelta;
    }

    public int getReservedDelta() {
        return reservedDelta;
    }

    public int getQtyAfter() {
        return qtyAfter;
    }

    public String getReason() {
        return reason;
    }

    public String getReferenceType() {
        return referenceType;
    }

    public String getReferenceId() {
        return referenceId;
    }

    public UUID getActorId() {
        return actorId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
