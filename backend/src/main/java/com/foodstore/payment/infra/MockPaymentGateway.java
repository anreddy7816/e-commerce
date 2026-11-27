package com.foodstore.payment.infra;

import com.foodstore.common.util.Hashing;
import com.foodstore.payment.application.PaymentGateway;
import com.foodstore.payment.application.PaymentSimulator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * In-memory stand-in for Razorpay (dev/test only, never in {@code prod}). It behaves like the real API for
 * what the backend uses, and lets tests and local developers "pay" via {@link #simulatePayment}. The secrets
 * are fixed, well-known values: signatures made with them prove nothing outside dev/test.
 */
@Component
@Profile("!prod")
@ConditionalOnProperty(prefix = "app.payments", name = "provider", havingValue = "mock", matchIfMissing = true)
public class MockPaymentGateway implements PaymentGateway, PaymentSimulator {

    public static final String KEY_ID = "rzp_test_mock";
    public static final String KEY_SECRET = "mock_key_secret";
    public static final String WEBHOOK_SECRET = "mock_webhook_secret";

    private record MockOrder(String id, long amountPaise, String currency, String receipt) {
    }

    private final Map<String, MockOrder> orders = new ConcurrentHashMap<>();
    private final Map<String, ProviderPayment> payments = new ConcurrentHashMap<>();
    private final Set<String> receipts = ConcurrentHashMap.newKeySet();
    private volatile boolean unavailable;

    @Override
    public String provider() {
        return "MOCK";
    }

    @Override
    public String keyId() {
        return KEY_ID;
    }

    @Override
    public String keySecret() {
        return KEY_SECRET;
    }

    @Override
    public String webhookSecret() {
        return WEBHOOK_SECRET;
    }

    @Override
    public ProviderOrder createOrder(long amountPaise, String currency, String receipt, Map<String, String> notes) {
        failIfDown();
        if (amountPaise < 100) {
            throw new PaymentProviderException("Order amount less than minimum amount allowed");
        }
        if (!receipts.add(receipt)) {
            throw new PaymentProviderException("Duplicate request. This request has already been processed.");
        }
        MockOrder o = new MockOrder("order_" + Hashing.randomToken(10), amountPaise, currency, receipt);
        orders.put(o.id(), o);
        return new ProviderOrder(o.id(), amountPaise, currency, "created");
    }

    @Override
    public ProviderPayment fetchPayment(String paymentId) {
        failIfDown();
        ProviderPayment p = payments.get(paymentId);
        if (p == null) {
            throw new PaymentProviderException("Razorpay returned 400: The id provided does not exist");
        }
        return p;
    }

    @Override
    public List<ProviderPayment> fetchOrderPayments(String providerOrderId) {
        failIfDown();
        List<ProviderPayment> result = new ArrayList<>();
        payments.values().stream().filter(p -> providerOrderId.equals(p.orderId())).forEach(result::add);
        return result;
    }

    // ------------------------------------------------------------------ simulation (dev/test)

    /** A customer pays (or fails to pay) for a provider order. Amount defaults to the order amount. */
    @Override
    public ProviderPayment simulatePayment(String providerOrderId, String status, Long amountPaise) {
        MockOrder o = orders.get(providerOrderId);
        if (o == null) {
            throw new IllegalArgumentException("Unknown mock order " + providerOrderId);
        }
        ProviderPayment p = new ProviderPayment("pay_" + Hashing.randomToken(10), providerOrderId,
                amountPaise == null ? o.amountPaise() : amountPaise, o.currency(), status, "upi",
                "failed".equals(status) ? "BAD_REQUEST_ERROR" : null,
                "failed".equals(status) ? "Payment was declined by the bank" : null);
        payments.put(p.id(), p);
        return p;
    }

    /** Changes the status the "provider" reports for an existing payment (e.g. authorized → captured). */
    public ProviderPayment setStatus(String paymentId, String status) {
        ProviderPayment p = payments.get(paymentId);
        ProviderPayment updated = new ProviderPayment(p.id(), p.orderId(), p.amountPaise(), p.currency(), status,
                p.method(), null, null);
        payments.put(paymentId, updated);
        return updated;
    }

    /** Simulates an outage: every call throws. */
    public void setUnavailable(boolean unavailable) {
        this.unavailable = unavailable;
    }

    public void reset() {
        orders.clear();
        payments.clear();
        receipts.clear();
        unavailable = false;
    }

    private void failIfDown() {
        if (unavailable) {
            throw new PaymentProviderException("Mock payment provider is unavailable");
        }
    }
}
