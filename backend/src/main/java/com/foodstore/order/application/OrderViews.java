package com.foodstore.order.application;

import com.foodstore.order.application.PaymentPort.PaymentSummary;
import com.foodstore.order.application.PaymentPort.RefundSummary;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read models of orders returned by the order services (never the entities). */
public final class OrderViews {

    private OrderViews() {
    }

    /**
     * Response of {@code POST /orders}. {@code guestAccessToken} is present only for guest orders and is the
     * only way (besides the email link) to open the order later: it's never shown again.
     */
    public record OrderPlaced(UUID orderId, String orderNumber, String status, String paymentMethod,
                              String paymentStatus, BigDecimal grandTotal, boolean paymentRequired,
                              Instant paymentDueAt, String guestAccessToken) {

        OrderPlaced withToken(String token) {
            return new OrderPlaced(orderId, orderNumber, status, paymentMethod, paymentStatus, grandTotal,
                    paymentRequired, paymentDueAt, token);
        }
    }

    public record OrderSummary(UUID id, String orderNumber, Instant placedAt, String status, String paymentMethod,
                               String paymentStatus, String codStatus, String fulfillmentStatus,
                               BigDecimal grandTotal, int itemCount, String firstItemName, String thumbUrl) {
    }

    public record AddressView(String name, String phone, String line1, String line2, String landmark, String city,
                              String stateCode, String pincode) {
    }

    public record ItemView(UUID id, UUID variantId, UUID productId, String productName, String variantName,
                           String sku, String hsnCode, String imageUrl, BigDecimal mrp, BigDecimal unitPrice,
                           int qty, BigDecimal lineSubtotal, BigDecimal discount, BigDecimal taxableValue,
                           BigDecimal gstRate, BigDecimal cgst, BigDecimal sgst, BigDecimal igst,
                           BigDecimal lineTotal) {
    }

    public record AmountsView(BigDecimal itemsSubtotal, BigDecimal discountTotal, BigDecimal shippingFee,
                              BigDecimal codFee, BigDecimal taxableTotal, BigDecimal cgstTotal,
                              BigDecimal sgstTotal, BigDecimal igstTotal, BigDecimal taxTotal,
                              BigDecimal grandTotal) {
    }

    /** The four independent status dimensions (docs/03 §1). */
    public record StatusView(String status, String paymentStatus, String codStatus, String fulfillmentStatus) {
    }

    public record CancellationView(Instant cancelledAt, String reason, String note, String cancelledBy) {
    }

    public record OrderDetail(UUID id, String orderNumber, Instant placedAt, Instant confirmedAt, Instant paidAt,
                              String paymentMethod, StatusView statuses, Instant paymentDueAt,
                              boolean canCancel, boolean canPay, String contactName, String contactEmail,
                              String contactPhone, AddressView shippingAddress, List<ItemView> items,
                              AmountsView amounts, String couponCode, boolean intraState, String customerNote,
                              CancellationView cancellation, List<PaymentSummary> payments,
                              List<RefundSummary> refunds) {
    }

    /** Admin view: the customer view plus account link and stock reservations. */
    public record AdminOrderDetail(OrderDetail order, UUID userId, boolean guest,
                                   List<ReservationLine> reservations) {
    }

    public record ReservationLine(UUID batchId, UUID variantId, UUID orderItemId, int qty, String status,
                                  Instant expiresAt) {
    }

    /** What the payment module needs to start a payment. */
    public record PayableOrder(UUID orderId, String orderNumber, BigDecimal amount, String customerName,
                               String email, String phone) {
    }
}
