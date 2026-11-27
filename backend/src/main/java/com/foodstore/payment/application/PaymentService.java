package com.foodstore.payment.application;

import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.money.Money;
import com.foodstore.common.util.Hashing;
import com.foodstore.order.application.OrderService;
import com.foodstore.order.application.OrderService.OrderAccess;
import com.foodstore.order.application.OrderViews.OrderDetail;
import com.foodstore.order.application.OrderViews.PayableOrder;
import com.foodstore.payment.application.PaymentGateway.PaymentProviderException;
import com.foodstore.payment.application.PaymentGateway.ProviderOrder;
import com.foodstore.payment.application.PaymentGateway.ProviderPayment;
import com.foodstore.payment.domain.Payment;
import com.foodstore.payment.infra.PaymentRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Browser Checkout flow (docs/03 §4): create a provider order for an unpaid order, then verify the callback.
 * The callback alone is never trusted: its signature is checked, and the payment is fetched from the provider
 * API before anything changes.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentGateway gateway;
    private final PaymentRepository payments;
    private final PaymentStateService state;
    private final OrderService orders;

    public PaymentService(PaymentGateway gateway, PaymentRepository payments, PaymentStateService state,
                          OrderService orders) {
        this.gateway = gateway;
        this.payments = payments;
        this.state = state;
        this.orders = orders;
    }

    public record Prefill(String name, String email, String contact) {
    }

    /** Everything Razorpay Checkout needs in the browser. */
    public record CheckoutSession(String keyId, String razorpayOrderId, long amountPaise, String currency,
                                  String orderNumber, Prefill prefill) {
    }

    /**
     * Returns the provider order to pay. The newest existing one is reused (Razorpay accepts several attempts
     * per order until one is captured), so double clicks never create two. The order row is locked meanwhile.
     */
    @Transactional
    public CheckoutSession startCheckout(UUID orderId, OrderAccess access) {
        PayableOrder po = orders.lockPayable(orderId, access);
        long paise = Money.toPaise(po.amount());
        Payment existing = payments.findFirstByOrderIdAndProviderOrderByCreatedAtDesc(orderId, gateway.provider())
                .filter(p -> p.getAmount().compareTo(po.amount()) == 0)
                .orElse(null);
        String providerOrderId;
        if (existing != null) {
            providerOrderId = existing.getProviderOrderId();
        } else {
            ProviderOrder created;
            try {
                // receipt must be unique per provider order (max 40 chars)
                created = gateway.createOrder(paise, "INR", po.orderNumber() + "-" + Hashing.randomToken(3),
                        Map.of("order_id", orderId.toString(), "order_number", po.orderNumber()));
            } catch (PaymentProviderException e) {
                log.warn("Could not create provider order for {}: {}", po.orderNumber(), e.getMessage());
                throw new ApiException(ErrorCode.PAYMENT_PROVIDER_ERROR,
                        "Online payment is temporarily unavailable. Please try again in a moment.");
            }
            if (created.amountPaise() != paise || !"INR".equalsIgnoreCase(created.currency())) {
                throw new ApiException(ErrorCode.PAYMENT_PROVIDER_ERROR, "Payment provider returned a different amount");
            }
            payments.save(new Payment(orderId, gateway.provider(), created.id(), po.amount()));
            providerOrderId = created.id();
        }
        orders.onPaymentAttempt(orderId);
        return new CheckoutSession(gateway.keyId(), providerOrderId, paise, "INR", po.orderNumber(),
                new Prefill(po.customerName(), po.email(), po.phone()));
    }

    /**
     * Checkout success callback. Checks {@code HMAC_SHA256(provider_order_id + "|" + payment_id, key_secret)}
     * in constant time against the provider order we created for this order, then fetches the payment from the
     * provider and applies it. Not transactional: no database transaction is held during the API call.
     */
    public OrderDetail verify(UUID orderId, OrderAccess access, String razorpayOrderId, String razorpayPaymentId,
                              String signature) {
        orders.checkAccess(orderId, access);
        Payment attempt = payments.findFirstByOrderIdAndProviderAndProviderOrderId(orderId, gateway.provider(),
                razorpayOrderId).orElseThrow(() -> verificationFailed("unknown provider order"));
        String expected = Hashing.hmacSha256Hex(gateway.keySecret(),
                attempt.getProviderOrderId() + "|" + razorpayPaymentId);
        if (!Hashing.constantTimeEquals(expected, signature)) {
            throw verificationFailed("bad signature");
        }
        ProviderPayment p;
        try {
            p = gateway.fetchPayment(razorpayPaymentId);
        } catch (PaymentProviderException e) {
            log.warn("Could not fetch payment {} to verify order {}: {}", razorpayPaymentId, orderId, e.getMessage());
            throw new ApiException(ErrorCode.PAYMENT_PROVIDER_ERROR,
                    "We couldn't confirm your payment yet. If money was taken, your order will update automatically.");
        }
        if (!razorpayOrderId.equals(p.orderId())) {
            throw verificationFailed("payment belongs to another provider order");
        }
        state.apply(p);
        return orders.get(orderId, access);
    }

    /** Asks the provider about every attempt of the order and applies the answers (missed webhooks). */
    public void reconcile(UUID orderId) {
        List<String> providerOrders = payments.providerOrderIds(orderId, gateway.provider());
        for (String providerOrderId : providerOrders) {
            for (ProviderPayment p : gateway.fetchOrderPayments(providerOrderId)) {
                state.apply(p);
            }
        }
    }

    private static ApiException verificationFailed(String why) {
        log.warn("Payment verification failed: {}", why);
        return new ApiException(ErrorCode.PAYMENT_VERIFICATION_FAILED,
                "We couldn't verify this payment. If money was taken, your order will update automatically.");
    }
}
