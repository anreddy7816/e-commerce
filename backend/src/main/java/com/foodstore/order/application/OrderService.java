package com.foodstore.order.application;

import com.foodstore.common.audit.AuditService;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.web.PageResponse;
import com.foodstore.inventory.application.StockReservationService;
import com.foodstore.inventory.application.StockReservationService.ReserveLine;
import com.foodstore.order.application.OrderViews.AdminOrderDetail;
import com.foodstore.order.application.OrderViews.OrderDetail;
import com.foodstore.order.application.OrderViews.OrderSummary;
import com.foodstore.order.application.OrderViews.PayableOrder;
import com.foodstore.order.application.OrderViews.ReservationLine;
import com.foodstore.order.domain.Order;
import com.foodstore.order.domain.OrderItem;
import com.foodstore.order.infra.OrderItemRepository;
import com.foodstore.order.infra.OrderRepository;
import com.foodstore.promotion.application.CouponService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Order lifecycle after placement: cancellation, payment outcomes, payment timeouts, and order queries.
 * Every state change locks the order row first (then stock, then the coupon — always in that order).
 */
@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final StockReservationService stock;
    private final CouponService coupons;
    private final OrderSupport support;
    private final AuditService audit;
    private final Clock clock;

    public OrderService(OrderRepository orders, OrderItemRepository items, StockReservationService stock,
                        CouponService coupons, OrderSupport support, AuditService audit, Clock clock) {
        this.orders = orders;
        this.items = items;
        this.stock = stock;
        this.coupons = coupons;
        this.support = support;
        this.audit = audit;
        this.clock = clock;
    }

    /** Who is asking: a signed-in customer and/or the bearer of a guest order token. */
    public record OrderAccess(UUID userId, String guestToken) {
    }

    // ------------------------------------------------------------------ customer queries

    @Transactional(readOnly = true)
    public PageResponse<OrderSummary> listForCustomer(UUID userId, int page, int size) {
        var result = orders.findByUserId(userId, PageRequest.of(page, size,
                Sort.by(Sort.Direction.DESC, "placedAt").and(Sort.by(Sort.Direction.DESC, "id"))));
        return summaries(result);
    }

    @Transactional(readOnly = true)
    public OrderDetail get(UUID orderId, OrderAccess access) {
        return support.detail(support.findAccessible(orderId, access));
    }

    // ------------------------------------------------------------------ cancellation

    @Transactional
    public OrderDetail cancelByCustomer(UUID orderId, OrderAccess access, String note) {
        Order o = support.lockAccessible(orderId, access);
        if (!o.customerCancellable()) {
            throw new ApiException(ErrorCode.ORDER_NOT_CANCELLABLE, o.getStatus() == Order.Status.CANCELLED
                    ? "This order is already cancelled"
                    : "This order is already being prepared and can't be cancelled online. Please contact us.");
        }
        cancel(o, Order.CancelReason.CUSTOMER_REQUEST, note, Order.Actor.CUSTOMER);
        return support.detail(o);
    }

    @Transactional
    public AdminOrderDetail cancelByAdmin(UUID orderId, Order.CancelReason reason, String note) {
        Order o = orders.findByIdForUpdate(orderId).orElseThrow(ApiException::notFound);
        if (!o.adminCancellable()) {
            throw new ApiException(ErrorCode.ORDER_NOT_CANCELLABLE,
                    "Only unpaid orders and confirmed orders that haven't shipped can be cancelled");
        }
        if (reason == Order.CancelReason.PAYMENT_TIMEOUT) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "PAYMENT_TIMEOUT is set by the system only");
        }
        Map<String, Object> before = o.auditSnapshot();
        cancel(o, reason == null ? Order.CancelReason.ADMIN : reason, note, Order.Actor.ADMIN);
        Map<String, Object> after = o.auditSnapshot();
        after.put("note", note);
        audit.record("ORDER_CANCELLED", "ORDER", orderId, before, after);
        return adminDetail(o);
    }

    /**
     * Stock goes back (released if unpaid, returned to its batches if sold), the coupon use is given back, a
     * paid order gets an APPROVED refund for the amount paid, and the customer is told.
     */
    private void cancel(Order o, Order.CancelReason reason, String note, Order.Actor by) {
        if (o.getStatus() == Order.Status.PENDING_PAYMENT) {
            stock.release(o.getId(), reason == Order.CancelReason.PAYMENT_TIMEOUT);
        } else {
            stock.returnCommitted(o.getId());
        }
        coupons.release(o.getId());
        o.cancel(reason, trim(note), by, clock.instant());
        BigDecimal refund = null;
        if (o.getPaymentStatus() == Order.PaymentStatus.PAID) {
            refund = o.getGrandTotal();
            support.payments().requestRefund(o.getId(), o.getPaidPaymentId(), refund,
                    PaymentPort.RefundType.CANCELLATION, "Order " + o.getOrderNumber() + " cancelled");
        }
        support.queueCancellation(o, refund);
    }

    // ------------------------------------------------------------------ payment timeouts

    /** Unpaid orders whose payment window has closed (the expiry job checks each with the provider first). */
    @Transactional(readOnly = true)
    public List<UUID> overduePendingOrders(int limit) {
        return orders.findOverduePendingIds(clock.instant(), PageRequest.of(0, limit));
    }

    /** Unpaid orders older than {@code age}, for payment reconciliation (missed webhooks). */
    @Transactional(readOnly = true)
    public List<UUID> pendingOrdersOlderThan(Duration age, int limit) {
        return orders.findPendingPlacedBefore(clock.instant().minus(age), PageRequest.of(0, limit));
    }

    /**
     * Cancels the order with reason PAYMENT_TIMEOUT if it is still unpaid and overdue. Call only after the
     * provider has been asked about the order's payments ({@link PaymentPort#reconcile}).
     *
     * @return true if the order was cancelled
     */
    @Transactional
    public boolean expireIfOverdue(UUID orderId) {
        Order o = orders.findByIdForUpdate(orderId).orElseThrow(ApiException::notFound);
        if (o.getStatus() != Order.Status.PENDING_PAYMENT || o.getPaymentDueAt() == null
                || o.getPaymentDueAt().isAfter(clock.instant())) {
            return false;
        }
        Map<String, Object> before = o.auditSnapshot();
        cancel(o, Order.CancelReason.PAYMENT_TIMEOUT, null, Order.Actor.SYSTEM);
        audit.recordAs(null, "SYSTEM", "ORDER_PAYMENT_TIMEOUT", "ORDER", orderId, before, o.auditSnapshot());
        return true;
    }

    // ------------------------------------------------------------------ called by the payment module

    /**
     * Checks the caller may pay for the order and that it is waiting for payment, and locks the order row
     * until the caller's transaction ends (so two payment starts for one order run one after the other).
     */
    @Transactional
    public PayableOrder lockPayable(UUID orderId, OrderAccess access) {
        Order o = support.lockAccessible(orderId, access);
        if (o.getPaymentMethod() != Order.PaymentMethod.ONLINE) {
            throw new ApiException(ErrorCode.ORDER_NOT_PAYABLE, "This is a cash-on-delivery order");
        }
        if (o.getPaymentStatus() == Order.PaymentStatus.PAID) {
            throw new ApiException(ErrorCode.ORDER_NOT_PAYABLE, "This order is already paid");
        }
        if (!support.paymentWindowOpen(o)) {
            throw new ApiException(ErrorCode.ORDER_NOT_PAYABLE, o.getStatus() == Order.Status.CANCELLED
                    ? "This order was cancelled" : "The time to pay for this order has passed");
        }
        return new PayableOrder(o.getId(), o.getOrderNumber(), o.getGrandTotal(), o.getContactName(),
                o.getContactEmail(), o.getContactPhone());
    }

    /** Checks access only (verifying a payment must work even just after the window closed). */
    @Transactional(readOnly = true)
    public void checkAccess(UUID orderId, OrderAccess access) {
        support.findAccessible(orderId, access);
    }

    /** What a captured payment did to the order, so the payment module knows whether money must go back. */
    public enum CaptureOutcome {
        /** The order is now confirmed and paid. */
        CONFIRMED,
        /** This payment was already applied (duplicate event). */
        ALREADY_APPLIED,
        /** The order was paid by another payment: refund this one. */
        DUPLICATE_PAYMENT,
        /** The order was cancelled (by the customer/admin, or timed out and its stock is gone): refund. */
        ORDER_CANCELLED,
        /** The amount doesn't match the order total: not applied, needs a person to look at it. */
        AMOUNT_MISMATCH
    }

    /**
     * A payment for the order was captured. Joins the payment module's transaction.
     * A late payment for an order cancelled by the payment timeout re-reserves stock and reinstates the order
     * if it can (docs/03 §1.2); otherwise the money is refunded.
     */
    @Transactional
    public CaptureOutcome onPaymentCaptured(UUID orderId, UUID paymentId, BigDecimal amount) {
        Order o = orders.findByIdForUpdate(orderId).orElseThrow(ApiException::notFound);
        if (o.getPaidPaymentId() != null) {
            return o.getPaidPaymentId().equals(paymentId) ? CaptureOutcome.ALREADY_APPLIED
                    : CaptureOutcome.DUPLICATE_PAYMENT;
        }
        if (amount.compareTo(o.getGrandTotal()) != 0) {
            log.error("Payment {} for order {} captured {} but the order total is {} — not applied",
                    paymentId, o.getOrderNumber(), amount, o.getGrandTotal());
            return CaptureOutcome.AMOUNT_MISMATCH;
        }
        Instant now = clock.instant();
        Map<String, Object> before = o.auditSnapshot();
        if (o.getStatus() == Order.Status.PENDING_PAYMENT) {
            stock.commit(orderId);
            coupons.confirm(orderId);
            o.confirmPayment(paymentId, now);
            support.releaseConfirmation(o);
            return CaptureOutcome.CONFIRMED;
        }
        if (o.getStatus() == Order.Status.CANCELLED && o.getCancelReason() == Order.CancelReason.PAYMENT_TIMEOUT) {
            List<ReserveLine> lines = items.findByOrderIdOrderByLineNoAsc(orderId).stream()
                    .map(i -> new ReserveLine(i.getId(), i.getVariantId(), i.getQty())).toList();
            if (stock.reserve(orderId, lines, null).isEmpty()) {
                stock.commit(orderId);
                coupons.confirm(orderId);
                o.confirmPayment(paymentId, now);
                support.releaseConfirmation(o);
                audit.recordAs(null, "SYSTEM", "ORDER_REINSTATED_LATE_PAYMENT", "ORDER", orderId, before,
                        o.auditSnapshot());
                log.info("Order {} reinstated: payment arrived after the payment window", o.getOrderNumber());
                return CaptureOutcome.CONFIRMED;
            }
            log.warn("Order {} paid after its payment window but stock is gone: refunding", o.getOrderNumber());
        }
        o.markPaid(paymentId, now);
        audit.recordAs(null, "SYSTEM", "ORDER_PAID_AFTER_CANCEL", "ORDER", orderId, before, o.auditSnapshot());
        return CaptureOutcome.ORDER_CANCELLED;
    }

    @Transactional
    public void onPaymentFailed(UUID orderId) {
        orders.findByIdForUpdate(orderId).ifPresent(Order::markPaymentFailed);
    }

    /** The customer started another payment attempt after a failure. */
    @Transactional
    public void onPaymentAttempt(UUID orderId) {
        orders.findByIdForUpdate(orderId).ifPresent(Order::markPaymentRetrying);
    }

    /** Total of completed refunds changed (refunds of duplicate payments excluded). */
    @Transactional
    public void onRefundsCompleted(UUID orderId, BigDecimal totalRefunded) {
        orders.findByIdForUpdate(orderId).ifPresent(o -> o.applyRefunded(totalRefunded));
    }

    // ------------------------------------------------------------------ admin queries

    public record AdminFilter(Order.Status status, Order.PaymentStatus paymentStatus,
                              Order.PaymentMethod paymentMethod, Order.FulfillmentStatus fulfillmentStatus,
                              Instant from, Instant to, String q) {
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderSummary> adminList(AdminFilter f, int page, int size) {
        String q = f.q() == null || f.q().isBlank() ? null : f.q().strip();
        // concrete bounds instead of nullable timestamp parameters (PostgreSQL can't type a bare NULL)
        Instant from = f.from() == null ? Instant.EPOCH : f.from();
        Instant to = f.to() == null ? Instant.parse("9999-12-31T00:00:00Z") : f.to();
        var result = orders.search(f.status(), f.paymentStatus(), f.paymentMethod(), f.fulfillmentStatus(), from,
                to, q, PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "placedAt")));
        return summaries(result);
    }

    @Transactional(readOnly = true)
    public AdminOrderDetail adminGet(UUID orderId) {
        return adminDetail(orders.findById(orderId).orElseThrow(ApiException::notFound));
    }

    private AdminOrderDetail adminDetail(Order o) {
        List<ReservationLine> reservations = stock.ofOrder(o.getId()).stream()
                .map(r -> new ReservationLine(r.batchId(), r.variantId(), r.orderItemId(), r.qty(), r.status(),
                        r.expiresAt()))
                .toList();
        return new AdminOrderDetail(support.detail(o), o.getUserId(), o.getUserId() == null, reservations);
    }

    private PageResponse<OrderSummary> summaries(org.springframework.data.domain.Page<Order> page) {
        List<UUID> ids = page.getContent().stream().map(Order::getId).toList();
        Map<UUID, List<OrderItem>> byOrder = ids.isEmpty() ? Map.of()
                : items.findByOrderIdInOrderByLineNoAsc(ids).stream()
                .collect(Collectors.groupingBy(OrderItem::getOrderId));
        return PageResponse.of(page, o -> {
            List<OrderItem> lines = byOrder.getOrDefault(o.getId(), List.of());
            OrderItem first = lines.isEmpty() ? null : lines.get(0);
            return new OrderSummary(o.getId(), o.getOrderNumber(), o.getPlacedAt(), o.getStatus().name(),
                    o.getPaymentMethod().name(), o.getPaymentStatus().name(), o.getCodStatus().name(),
                    o.getFulfillmentStatus().name(), o.getGrandTotal(),
                    lines.stream().mapToInt(OrderItem::getQty).sum(),
                    first == null ? null : first.getProductName() + " – " + first.getVariantName(),
                    first == null ? null : first.getImageUrl());
        });
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
