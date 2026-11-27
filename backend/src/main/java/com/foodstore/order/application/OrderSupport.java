package com.foodstore.order.application;

import com.foodstore.common.error.ApiException;
import com.foodstore.common.settings.StoreSettings;
import com.foodstore.common.util.Hashing;
import com.foodstore.notification.application.MessageTemplates.Template;
import com.foodstore.notification.application.NotificationService;
import com.foodstore.notification.application.NotificationService.Recipient;
import com.foodstore.order.application.OrderViews.AddressView;
import com.foodstore.order.application.OrderViews.AmountsView;
import com.foodstore.order.application.OrderViews.CancellationView;
import com.foodstore.order.application.OrderViews.ItemView;
import com.foodstore.order.application.OrderViews.OrderDetail;
import com.foodstore.order.application.OrderViews.StatusView;
import com.foodstore.order.domain.Order;
import com.foodstore.order.domain.OrderItem;
import com.foodstore.order.infra.OrderItemRepository;
import com.foodstore.order.infra.OrderRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Shared order-module helpers: access checks, view mapping and customer messages. */
@Component
class OrderSupport {

    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final ObjectProvider<PaymentPort> payments;
    private final NotificationService notifications;
    private final StoreSettings settings;
    private final Clock clock;
    private final String storefrontBaseUrl;

    OrderSupport(OrderRepository orders, OrderItemRepository items, ObjectProvider<PaymentPort> payments,
                 NotificationService notifications, StoreSettings settings, Clock clock,
                 @Value("${app.storefront.base-url:http://localhost:3000}") String storefrontBaseUrl) {
        this.orders = orders;
        this.items = items;
        this.payments = payments;
        this.notifications = notifications;
        this.settings = settings;
        this.clock = clock;
        this.storefrontBaseUrl = storefrontBaseUrl.replaceAll("/+$", "");
    }

    PaymentPort payments() {
        PaymentPort port = payments.getIfAvailable();
        if (port == null) {
            throw new IllegalStateException("No payment module available");
        }
        return port;
    }

    /**
     * Customer/guest access rule (docs/03 §6): an account order is visible only to its owner; a guest order only
     * with its access token. Anything else is a 404, so order ids can't be probed.
     */
    static boolean canAccess(Order o, OrderService.OrderAccess access) {
        if (o.getUserId() != null) {
            return o.getUserId().equals(access.userId());
        }
        String token = access.guestToken();
        return token != null && !token.isBlank() && o.getGuestAccessTokenHash() != null
                && Hashing.constantTimeEquals(Hashing.sha256Hex(token.strip()), o.getGuestAccessTokenHash());
    }

    Order lockAccessible(UUID orderId, OrderService.OrderAccess access) {
        Order o = orders.findByIdForUpdate(orderId).orElseThrow(ApiException::notFound);
        if (!canAccess(o, access)) {
            throw ApiException.notFound();
        }
        return o;
    }

    Order findAccessible(UUID orderId, OrderService.OrderAccess access) {
        Order o = orders.findById(orderId).orElseThrow(ApiException::notFound);
        if (!canAccess(o, access)) {
            throw ApiException.notFound();
        }
        return o;
    }

    boolean paymentWindowOpen(Order o) {
        return o.getStatus() == Order.Status.PENDING_PAYMENT
                && (o.getPaymentDueAt() == null || o.getPaymentDueAt().isAfter(clock.instant()));
    }

    OrderDetail detail(Order o) {
        List<OrderItem> lines = items.findByOrderIdOrderByLineNoAsc(o.getId());
        PaymentPort port = payments();
        Order.Address a = o.shippingAddress();
        Order.Amounts m = o.amounts();
        CancellationView cancellation = o.getCancelledAt() == null ? null : new CancellationView(o.getCancelledAt(),
                o.getCancelReason() == null ? null : o.getCancelReason().name(), o.getCancelNote(),
                o.getCancelledBy() == null ? null : o.getCancelledBy().name());
        return new OrderDetail(o.getId(), o.getOrderNumber(), o.getPlacedAt(), o.getConfirmedAt(), o.getPaidAt(),
                o.getPaymentMethod().name(),
                new StatusView(o.getStatus().name(), o.getPaymentStatus().name(), o.getCodStatus().name(),
                        o.getFulfillmentStatus().name()),
                o.getPaymentDueAt(), o.customerCancellable(), paymentWindowOpen(o), o.getContactName(),
                o.getContactEmail(), o.getContactPhone(),
                new AddressView(a.name(), a.phone(), a.line1(), a.line2(), a.landmark(), a.city(), a.stateCode(),
                        a.pincode()),
                lines.stream().map(OrderSupport::item).toList(),
                new AmountsView(m.itemsSubtotal(), m.discountTotal(), m.shippingFee(), m.codFee(), m.taxableTotal(),
                        m.cgstTotal(), m.sgstTotal(), m.igstTotal(), m.taxTotal(), m.grandTotal()),
                o.getCouponCode(), o.isIntraState(), o.getCustomerNote(), cancellation,
                port.payments(o.getId()), port.refunds(o.getId()));
    }

    static ItemView item(OrderItem i) {
        return new ItemView(i.getId(), i.getVariantId(), i.getProductId(), i.getProductName(), i.getVariantName(),
                i.getSku(), i.getHsnCode(), i.getImageUrl(), i.getMrp(), i.getUnitPrice(), i.getQty(),
                i.getLineSubtotal(), i.getLineDiscount(), i.getTaxableValue(), i.getGstRate(), i.getCgst(),
                i.getSgst(), i.getIgst(), i.getLineTotal());
    }

    // ------------------------------------------------------------------ customer messages

    /**
     * Queues the confirmation. For online orders it's queued at placement but held until the payment is
     * captured (so a guest's one-time link token can be included without keeping it anywhere else).
     */
    void queueConfirmation(Order o, List<OrderItem> lines, String guestToken, boolean hold) {
        Map<String, Object> p = basePayload(o);
        p.put("grandTotal", o.getGrandTotal().toPlainString());
        p.put("paymentMethod", o.getPaymentMethod().name());
        p.put("items", lines.stream().map(l -> l.getQty() + " × " + l.getProductName() + " – " + l.getVariantName())
                .toList());
        Order.Address a = o.shippingAddress();
        p.put("deliverTo", a.name() + ", " + a.city() + " " + a.pincode());
        if (guestToken != null) {
            p.put("secret.guestToken", guestToken);
        }
        notifications.notifyCustomer(Template.ORDER_CONFIRMED, recipient(o), p, o.getId().toString(), hold);
    }

    /** Sends the held confirmation, or queues one now if none is held (late payment after a timeout). */
    void releaseConfirmation(Order o) {
        if (!notifications.releaseHeld(Template.ORDER_CONFIRMED, o.getId().toString())) {
            queueConfirmation(o, items.findByOrderIdOrderByLineNoAsc(o.getId()), null, false);
        }
    }

    void queueCancellation(Order o, BigDecimal refundAmount) {
        notifications.discardHeld(Template.ORDER_CONFIRMED, o.getId().toString());
        Map<String, Object> p = basePayload(o);
        p.put("reason", switch (o.getCancelReason()) {
            case PAYMENT_TIMEOUT -> "payment not received in time";
            case CUSTOMER_REQUEST -> "cancelled at your request";
            default -> null;
        });
        if (refundAmount != null) {
            p.put("refundAmount", refundAmount.toPlainString());
        }
        notifications.notifyCustomer(Template.ORDER_CANCELLED, recipient(o), p, o.getId().toString(), false);
    }

    private Map<String, Object> basePayload(Order o) {
        Map<String, Object> p = new HashMap<>();
        p.put("storeName", settings.storeName());
        p.put("customerName", o.getContactName());
        p.put("orderNumber", o.getOrderNumber());
        p.put("orderUrl", storefrontBaseUrl + "/orders/" + o.getId());
        return p;
    }

    private static Recipient recipient(Order o) {
        return new Recipient(o.getContactEmail(), o.getContactPhone());
    }
}
