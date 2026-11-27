package com.foodstore.order.domain;

import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * An order: immutable snapshots (address, amounts) plus four independent status dimensions, each changed only
 * through the guarded methods below (docs/03 §1). Invalid transitions throw {@code INVALID_STATE_TRANSITION}.
 */
@Entity
@Table(name = "orders")
public class Order extends BaseEntity {

    public enum Status { PENDING_PAYMENT, CONFIRMED, CANCELLED, COMPLETED }

    public enum PaymentMethod { ONLINE, COD }

    public enum PaymentStatus { NOT_REQUIRED, PENDING, PAID, FAILED, PARTIALLY_REFUNDED, REFUNDED }

    public enum CodStatus { NOT_APPLICABLE, PENDING_COLLECTION, COLLECTED, REMITTED, NOT_COLLECTED }

    public enum FulfillmentStatus {
        UNFULFILLED, PACKED, SHIPPED, OUT_FOR_DELIVERY, DELIVERED, DELIVERY_FAILED, RTO_IN_TRANSIT, RETURNED_TO_ORIGIN
    }

    public enum CancelReason { CUSTOMER_REQUEST, PAYMENT_TIMEOUT, ADMIN, OUT_OF_STOCK, FRAUD_SUSPECTED, OTHER }

    public enum Actor { CUSTOMER, ADMIN, SYSTEM }

    /** Shipping address snapshot. */
    public record Address(String name, String phone, String line1, String line2, String landmark, String city,
                          String stateCode, String pincode) {
    }

    /** Amount snapshot. */
    public record Amounts(BigDecimal itemsSubtotal, BigDecimal discountTotal, BigDecimal shippingFee,
                          BigDecimal codFee, BigDecimal taxableTotal, BigDecimal cgstTotal, BigDecimal sgstTotal,
                          BigDecimal igstTotal, BigDecimal taxTotal, BigDecimal grandTotal) {
    }

    @Column(name = "order_number", nullable = false, updatable = false)
    private String orderNumber;

    @Column(name = "user_id", updatable = false)
    private UUID userId;

    @Column(name = "contact_name", nullable = false)
    private String contactName;

    @Column(name = "contact_email", columnDefinition = "citext")
    private String contactEmail;

    @Column(name = "contact_phone", nullable = false)
    private String contactPhone;

    @Column(name = "guest_access_token_hash")
    private String guestAccessTokenHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, updatable = false)
    private PaymentMethod paymentMethod;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false)
    private PaymentStatus paymentStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "cod_status", nullable = false)
    private CodStatus codStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "fulfillment_status", nullable = false)
    private FulfillmentStatus fulfillmentStatus = FulfillmentStatus.UNFULFILLED;

    @Column(name = "ship_name", nullable = false, updatable = false)
    private String shipName;
    @Column(name = "ship_phone", nullable = false, updatable = false)
    private String shipPhone;
    @Column(name = "ship_line1", nullable = false, updatable = false)
    private String shipLine1;
    @Column(name = "ship_line2", updatable = false)
    private String shipLine2;
    @Column(name = "ship_landmark", updatable = false)
    private String shipLandmark;
    @Column(name = "ship_city", nullable = false, updatable = false)
    private String shipCity;
    @Column(name = "ship_state_code", nullable = false, updatable = false)
    private String shipStateCode;
    @Column(name = "ship_pincode", nullable = false, updatable = false)
    private String shipPincode;

    @Column(name = "items_subtotal", nullable = false, updatable = false)
    private BigDecimal itemsSubtotal;
    @Column(name = "discount_total", nullable = false, updatable = false)
    private BigDecimal discountTotal;
    @Column(name = "shipping_fee", nullable = false, updatable = false)
    private BigDecimal shippingFee;
    @Column(name = "cod_fee", nullable = false, updatable = false)
    private BigDecimal codFee;
    @Column(name = "taxable_total", nullable = false, updatable = false)
    private BigDecimal taxableTotal;
    @Column(name = "cgst_total", nullable = false, updatable = false)
    private BigDecimal cgstTotal;
    @Column(name = "sgst_total", nullable = false, updatable = false)
    private BigDecimal sgstTotal;
    @Column(name = "igst_total", nullable = false, updatable = false)
    private BigDecimal igstTotal;
    @Column(name = "tax_total", nullable = false, updatable = false)
    private BigDecimal taxTotal;
    @Column(name = "grand_total", nullable = false, updatable = false)
    private BigDecimal grandTotal;

    @Column(name = "coupon_code", columnDefinition = "citext", updatable = false)
    private String couponCode;

    @Column(name = "intra_state", nullable = false, updatable = false)
    private boolean intraState;

    @Column(name = "customer_note", updatable = false)
    private String customerNote;

    @Column(name = "paid_payment_id")
    private UUID paidPaymentId;

    @Column(name = "payment_due_at")
    private Instant paymentDueAt;

    @Column(name = "placed_at", nullable = false, updatable = false)
    private Instant placedAt;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "cancel_reason")
    private CancelReason cancelReason;

    @Column(name = "cancel_note")
    private String cancelNote;

    @Enumerated(EnumType.STRING)
    @Column(name = "cancelled_by")
    private Actor cancelledBy;

    protected Order() {
    }

    public Order(String orderNumber, UUID userId, String contactName, String contactEmail, String contactPhone,
                 String guestAccessTokenHash, PaymentMethod method, Address ship, Amounts a, String couponCode,
                 boolean intraState, String customerNote, Instant placedAt, Instant paymentDueAt) {
        this.orderNumber = orderNumber;
        this.userId = userId;
        this.contactName = contactName;
        this.contactEmail = contactEmail;
        this.contactPhone = contactPhone;
        this.guestAccessTokenHash = guestAccessTokenHash;
        this.paymentMethod = method;
        this.shipName = ship.name();
        this.shipPhone = ship.phone();
        this.shipLine1 = ship.line1();
        this.shipLine2 = ship.line2();
        this.shipLandmark = ship.landmark();
        this.shipCity = ship.city();
        this.shipStateCode = ship.stateCode();
        this.shipPincode = ship.pincode();
        this.itemsSubtotal = a.itemsSubtotal();
        this.discountTotal = a.discountTotal();
        this.shippingFee = a.shippingFee();
        this.codFee = a.codFee();
        this.taxableTotal = a.taxableTotal();
        this.cgstTotal = a.cgstTotal();
        this.sgstTotal = a.sgstTotal();
        this.igstTotal = a.igstTotal();
        this.taxTotal = a.taxTotal();
        this.grandTotal = a.grandTotal();
        this.couponCode = couponCode;
        this.intraState = intraState;
        this.customerNote = customerNote;
        this.placedAt = placedAt;
        if (method == PaymentMethod.COD) {
            status = Status.CONFIRMED;
            confirmedAt = placedAt;
            paymentStatus = PaymentStatus.NOT_REQUIRED;
            codStatus = CodStatus.PENDING_COLLECTION;
        } else {
            status = Status.PENDING_PAYMENT;
            paymentStatus = PaymentStatus.PENDING;
            codStatus = CodStatus.NOT_APPLICABLE;
            this.paymentDueAt = paymentDueAt;
        }
    }

    // ------------------------------------------------------------------ transitions

    /** Online payment captured for this order while it was waiting for it. */
    public void confirmPayment(UUID paymentId, Instant now) {
        if (status != Status.PENDING_PAYMENT && !(status == Status.CANCELLED
                && cancelReason == CancelReason.PAYMENT_TIMEOUT)) {
            throw invalid("confirm payment of a " + status + " order");
        }
        status = Status.CONFIRMED;
        confirmedAt = now;
        markPaid(paymentId, now);
        // a timed-out order brought back by a late payment is no longer cancelled
        cancelledAt = null;
        cancelReason = null;
        cancelNote = null;
        cancelledBy = null;
        paymentDueAt = null;
    }

    /** Records money received for an order that can't be confirmed (it will be refunded). */
    public void markPaid(UUID paymentId, Instant now) {
        if (paymentMethod != PaymentMethod.ONLINE) {
            throw invalid("record an online payment for a COD order");
        }
        paymentStatus = PaymentStatus.PAID;
        paidPaymentId = paymentId;
        paidAt = now;
    }

    public void markPaymentFailed() {
        if (paymentStatus == PaymentStatus.PENDING) {
            paymentStatus = PaymentStatus.FAILED;
        }
    }

    /** A failed attempt doesn't end the order: the customer may retry until the payment window closes. */
    public void markPaymentRetrying() {
        if (paymentStatus == PaymentStatus.FAILED && status == Status.PENDING_PAYMENT) {
            paymentStatus = PaymentStatus.PENDING;
        }
    }

    /** Whether a customer may cancel now: unpaid, or confirmed but not yet packed. */
    public boolean customerCancellable() {
        return status == Status.PENDING_PAYMENT
                || (status == Status.CONFIRMED && fulfillmentStatus == FulfillmentStatus.UNFULFILLED);
    }

    /** Admins may cancel until the parcel leaves (packed orders included). */
    public boolean adminCancellable() {
        return status == Status.PENDING_PAYMENT || (status == Status.CONFIRMED
                && (fulfillmentStatus == FulfillmentStatus.UNFULFILLED || fulfillmentStatus == FulfillmentStatus.PACKED));
    }

    public void cancel(CancelReason reason, String note, Actor by, Instant now) {
        if (status != Status.PENDING_PAYMENT && status != Status.CONFIRMED) {
            throw new ApiException(ErrorCode.ORDER_NOT_CANCELLABLE, "This order is already " + status.name().toLowerCase());
        }
        status = Status.CANCELLED;
        cancelledAt = now;
        cancelReason = reason;
        cancelNote = note;
        cancelledBy = by;
        paymentDueAt = null;
        if (codStatus == CodStatus.PENDING_COLLECTION) {
            // nothing will be collected for an order cancelled before dispatch
            codStatus = CodStatus.NOT_COLLECTED;
        }
    }

    /** Refunds completed so far change the payment status (docs/03 §1.5). */
    public void applyRefunded(BigDecimal totalRefunded) {
        if (totalRefunded.signum() <= 0) {
            return;
        }
        paymentStatus = totalRefunded.compareTo(grandTotal) >= 0 ? PaymentStatus.REFUNDED
                : PaymentStatus.PARTIALLY_REFUNDED;
    }

    private ApiException invalid(String what) {
        return new ApiException(ErrorCode.INVALID_STATE_TRANSITION, "Can't " + what + " (order " + orderNumber + ")");
    }

    public Map<String, Object> auditSnapshot() {
        Map<String, Object> m = new HashMap<>();
        m.put("orderNumber", orderNumber);
        m.put("status", status.name());
        m.put("paymentStatus", paymentStatus.name());
        m.put("codStatus", codStatus.name());
        m.put("fulfillmentStatus", fulfillmentStatus.name());
        m.put("cancelReason", cancelReason == null ? null : cancelReason.name());
        return m;
    }

    public Address shippingAddress() {
        return new Address(shipName, shipPhone, shipLine1, shipLine2, shipLandmark, shipCity, shipStateCode, shipPincode);
    }

    public Amounts amounts() {
        return new Amounts(itemsSubtotal, discountTotal, shippingFee, codFee, taxableTotal, cgstTotal, sgstTotal,
                igstTotal, taxTotal, grandTotal);
    }

    // ------------------------------------------------------------------ getters

    public String getOrderNumber() {
        return orderNumber;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getContactName() {
        return contactName;
    }

    public String getContactEmail() {
        return contactEmail;
    }

    public String getContactPhone() {
        return contactPhone;
    }

    public String getGuestAccessTokenHash() {
        return guestAccessTokenHash;
    }

    public void setGuestAccessTokenHash(String hash) {
        this.guestAccessTokenHash = hash;
    }

    public Status getStatus() {
        return status;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public PaymentStatus getPaymentStatus() {
        return paymentStatus;
    }

    public CodStatus getCodStatus() {
        return codStatus;
    }

    public FulfillmentStatus getFulfillmentStatus() {
        return fulfillmentStatus;
    }

    public BigDecimal getGrandTotal() {
        return grandTotal;
    }

    public String getCouponCode() {
        return couponCode;
    }

    public boolean isIntraState() {
        return intraState;
    }

    public String getCustomerNote() {
        return customerNote;
    }

    public UUID getPaidPaymentId() {
        return paidPaymentId;
    }

    public Instant getPaymentDueAt() {
        return paymentDueAt;
    }

    public Instant getPlacedAt() {
        return placedAt;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public Instant getPaidAt() {
        return paidAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public CancelReason getCancelReason() {
        return cancelReason;
    }

    public String getCancelNote() {
        return cancelNote;
    }

    public Actor getCancelledBy() {
        return cancelledBy;
    }
}
