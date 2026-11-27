package com.foodstore.payment.application;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

/**
 * Port to the online payment provider. {@code RazorpayGateway} talks to Razorpay's REST API;
 * {@code MockPaymentGateway} (dev/test only) simulates it in memory. Amounts are integer paise at this
 * boundary (ADR-04).
 */
public interface PaymentGateway {

    /** Value stored in {@code payments.provider}: RAZORPAY or MOCK. */
    String provider();

    /** Public key the browser Checkout needs. */
    String keyId();

    /** Secret for the Checkout signature: HMAC_SHA256(order_id + "|" + payment_id). */
    String keySecret();

    /** Secret for webhook signatures: HMAC_SHA256(raw body). */
    String webhookSecret();

    ProviderOrder createOrder(long amountPaise, String currency, String receipt, Map<String, String> notes);

    ProviderPayment fetchPayment(String paymentId);

    /** Every attempt the provider knows for one of its orders. */
    List<ProviderPayment> fetchOrderPayments(String providerOrderId);

    record ProviderOrder(String id, long amountPaise, String currency, String status) {
    }

    /**
     * A payment as the provider reports it. {@code status}: created, authorized, captured, refunded or failed
     * (Razorpay's values). Built from the API or from a webhook's {@code payload.payment.entity}.
     */
    record ProviderPayment(String id, String orderId, long amountPaise, String currency, String status,
                           String method, String errorCode, String errorDescription) {

        public static ProviderPayment fromJson(JsonNode p) {
            return new ProviderPayment(text(p, "id"), text(p, "order_id"), p.path("amount").asLong(),
                    text(p, "currency"), text(p, "status"), text(p, "method"), text(p, "error_code"),
                    text(p, "error_description"));
        }

        private static String text(JsonNode n, String field) {
            JsonNode v = n.path(field);
            return v.isMissingNode() || v.isNull() ? null : v.asText();
        }
    }

    /** The provider could not be reached or rejected the call. */
    class PaymentProviderException extends RuntimeException {

        public PaymentProviderException(String message) {
            super(message);
        }

        public PaymentProviderException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
