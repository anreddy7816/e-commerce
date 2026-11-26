package com.foodstore.shipping.domain;

import com.foodstore.common.persistence.Uuids;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Fee tier for a zone: applies to orders worth at least {@code minOrderValue} (after discount). */
@Entity
@Table(name = "delivery_rates")
public class DeliveryRate {

    @Id
    private UUID id = Uuids.v7();

    @Column(nullable = false)
    private String zone;

    @Column(name = "min_order_value", nullable = false)
    private BigDecimal minOrderValue;

    @Column(nullable = false)
    private BigDecimal fee;

    @Column(name = "cod_fee", nullable = false)
    private BigDecimal codFee;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected DeliveryRate() {
    }

    public DeliveryRate(String zone, BigDecimal minOrderValue, BigDecimal fee, BigDecimal codFee) {
        this.zone = zone;
        this.minOrderValue = minOrderValue;
        this.fee = fee;
        this.codFee = codFee;
    }

    public UUID getId() {
        return id;
    }

    public String getZone() {
        return zone;
    }

    public BigDecimal getMinOrderValue() {
        return minOrderValue;
    }

    public BigDecimal getFee() {
        return fee;
    }

    public BigDecimal getCodFee() {
        return codFee;
    }
}
