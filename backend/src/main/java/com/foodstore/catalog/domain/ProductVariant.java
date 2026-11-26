package com.foodstore.catalog.domain;

import com.foodstore.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** A purchasable size of a product (e.g. "500 ml jar"), with its own SKU, MRP and selling price. */
@Entity
@Table(name = "product_variants")
public class ProductVariant extends BaseEntity {

    public enum Status { ACTIVE, INACTIVE }

    public enum Unit { G, KG, ML, L, PCS }

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(nullable = false)
    private String sku;

    @Column(nullable = false)
    private String name;

    @Column(name = "net_quantity_value", nullable = false)
    private BigDecimal netQuantityValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "net_quantity_unit", nullable = false)
    private Unit netQuantityUnit;

    @Column(nullable = false)
    private BigDecimal mrp;

    @Column(nullable = false)
    private BigDecimal price;

    @Column(name = "weight_grams", nullable = false)
    private int weightGrams;

    @Column(name = "length_cm")
    private BigDecimal lengthCm;

    @Column(name = "width_cm")
    private BigDecimal widthCm;

    @Column(name = "height_cm")
    private BigDecimal heightCm;

    @Column(name = "low_stock_threshold", nullable = false)
    private int lowStockThreshold = 5;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.ACTIVE;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    protected ProductVariant() {
    }

    public ProductVariant(UUID productId) {
        this.productId = productId;
    }

    public void update(String sku, String name, BigDecimal netQuantityValue, Unit netQuantityUnit, BigDecimal mrp,
                       BigDecimal price, int weightGrams, BigDecimal lengthCm, BigDecimal widthCm,
                       BigDecimal heightCm, int lowStockThreshold, Status status, int sortOrder) {
        this.sku = sku;
        this.name = name;
        this.netQuantityValue = netQuantityValue;
        this.netQuantityUnit = netQuantityUnit;
        this.mrp = mrp;
        this.price = price;
        this.weightGrams = weightGrams;
        this.lengthCm = lengthCm;
        this.widthCm = widthCm;
        this.heightCm = heightCm;
        this.lowStockThreshold = lowStockThreshold;
        this.status = status;
        this.sortOrder = sortOrder;
    }

    public Map<String, Object> auditSnapshot() {
        Map<String, Object> m = new HashMap<>();
        m.put("sku", sku);
        m.put("name", name);
        m.put("mrp", mrp == null ? null : mrp.toPlainString());
        m.put("price", price == null ? null : price.toPlainString());
        m.put("status", status.name());
        return m;
    }

    public UUID getProductId() {
        return productId;
    }

    public String getSku() {
        return sku;
    }

    public String getName() {
        return name;
    }

    public BigDecimal getNetQuantityValue() {
        return netQuantityValue;
    }

    public Unit getNetQuantityUnit() {
        return netQuantityUnit;
    }

    public BigDecimal getMrp() {
        return mrp;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public int getWeightGrams() {
        return weightGrams;
    }

    public BigDecimal getLengthCm() {
        return lengthCm;
    }

    public BigDecimal getWidthCm() {
        return widthCm;
    }

    public BigDecimal getHeightCm() {
        return heightCm;
    }

    public int getLowStockThreshold() {
        return lowStockThreshold;
    }

    public Status getStatus() {
        return status;
    }

    public int getSortOrder() {
        return sortOrder;
    }
}
