package com.foodstore.order.domain;

import com.foodstore.common.persistence.Uuids;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** One order line with a full price/tax/product snapshot. Never updated after placement. */
@Entity
@Immutable
@Table(name = "order_items")
public class OrderItem {

    @Id
    private UUID id = Uuids.v7();

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "line_no", nullable = false)
    private int lineNo;

    @Column(name = "variant_id", nullable = false)
    private UUID variantId;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "product_name", nullable = false)
    private String productName;

    @Column(name = "variant_name", nullable = false)
    private String variantName;

    @Column(nullable = false)
    private String sku;

    @Column(name = "hsn_code")
    private String hsnCode;

    @Column(name = "image_url")
    private String imageUrl;

    @Column(nullable = false)
    private BigDecimal mrp;

    @Column(name = "unit_price", nullable = false)
    private BigDecimal unitPrice;

    @Column(nullable = false)
    private int qty;

    @Column(name = "line_subtotal", nullable = false)
    private BigDecimal lineSubtotal;

    @Column(name = "line_discount", nullable = false)
    private BigDecimal lineDiscount;

    @Column(name = "taxable_value", nullable = false)
    private BigDecimal taxableValue;

    @Column(name = "gst_rate", nullable = false)
    private BigDecimal gstRate;

    @Column(nullable = false)
    private BigDecimal cgst;

    @Column(nullable = false)
    private BigDecimal sgst;

    @Column(nullable = false)
    private BigDecimal igst;

    @Column(name = "line_total", nullable = false)
    private BigDecimal lineTotal;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected OrderItem() {
    }

    /** Product facts at the time of purchase. */
    public record Snapshot(UUID variantId, UUID productId, String productName, String variantName, String sku,
                           String hsnCode, String imageUrl, BigDecimal mrp) {
    }

    /** Server-computed amounts of the line. */
    public record LineAmounts(BigDecimal unitPrice, int qty, BigDecimal lineSubtotal, BigDecimal lineDiscount,
                              BigDecimal taxableValue, BigDecimal gstRate, BigDecimal cgst, BigDecimal sgst,
                              BigDecimal igst, BigDecimal lineTotal) {
    }

    public OrderItem(UUID orderId, int lineNo, Snapshot s, LineAmounts a) {
        this.orderId = orderId;
        this.lineNo = lineNo;
        this.variantId = s.variantId();
        this.productId = s.productId();
        this.productName = s.productName();
        this.variantName = s.variantName();
        this.sku = s.sku();
        this.hsnCode = s.hsnCode();
        this.imageUrl = s.imageUrl();
        this.mrp = s.mrp();
        this.unitPrice = a.unitPrice();
        this.qty = a.qty();
        this.lineSubtotal = a.lineSubtotal();
        this.lineDiscount = a.lineDiscount();
        this.taxableValue = a.taxableValue();
        this.gstRate = a.gstRate();
        this.cgst = a.cgst();
        this.sgst = a.sgst();
        this.igst = a.igst();
        this.lineTotal = a.lineTotal();
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public int getLineNo() {
        return lineNo;
    }

    public UUID getVariantId() {
        return variantId;
    }

    public UUID getProductId() {
        return productId;
    }

    public String getProductName() {
        return productName;
    }

    public String getVariantName() {
        return variantName;
    }

    public String getSku() {
        return sku;
    }

    public String getHsnCode() {
        return hsnCode;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public BigDecimal getMrp() {
        return mrp;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public int getQty() {
        return qty;
    }

    public BigDecimal getLineSubtotal() {
        return lineSubtotal;
    }

    public BigDecimal getLineDiscount() {
        return lineDiscount;
    }

    public BigDecimal getTaxableValue() {
        return taxableValue;
    }

    public BigDecimal getGstRate() {
        return gstRate;
    }

    public BigDecimal getCgst() {
        return cgst;
    }

    public BigDecimal getSgst() {
        return sgst;
    }

    public BigDecimal getIgst() {
        return igst;
    }

    public BigDecimal getLineTotal() {
        return lineTotal;
    }
}
