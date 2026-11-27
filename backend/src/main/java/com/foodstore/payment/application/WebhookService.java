package com.foodstore.payment.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.util.Hashing;
import com.foodstore.payment.application.PaymentGateway.ProviderPayment;
import com.foodstore.payment.infra.PaymentEventStore;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Razorpay webhooks (docs/03 §4). The signature ({@code X-Razorpay-Signature} = hex HMAC-SHA256 of the raw body
 * with the webhook secret) is checked before anything is stored; unauthenticated calls get 400 and leave no
 * trace except a log line. Each event is stored once (deduped on {@code x-razorpay-event-id}) and then applied.
 * A processing failure is recorded on the event and still answered with 2xx: the reconciliation job asks the
 * provider again, so nothing is lost, and the provider doesn't disable the webhook after repeated failures.
 */
@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    /** Events that carry a payment entity we apply. */
    static final Set<String> PAYMENT_EVENTS = Set.of("payment.authorized", "payment.captured", "payment.failed",
            "order.paid");

    /** Personal or instrument data never written to our event log. */
    private static final Set<String> REDACTED = Set.of("email", "contact", "vpa", "card", "bank_account", "card_id",
            "token_id", "customer_id", "upi", "acquirer_data", "notes");

    private final PaymentGateway gateway;
    private final PaymentStateService state;
    private final PaymentEventStore events;
    private final ObjectMapper json;
    private final Clock clock;

    public WebhookService(PaymentGateway gateway, PaymentStateService state, PaymentEventStore events,
                          ObjectMapper json, Clock clock) {
        this.gateway = gateway;
        this.state = state;
        this.events = events;
        this.json = json;
        this.clock = clock;
    }

    public enum Outcome { PROCESSED, DUPLICATE, IGNORED, FAILED }

    public Outcome receive(byte[] rawBody, String signature, String eventIdHeader) {
        String secret = gateway.webhookSecret();
        if (secret == null || secret.isBlank() || signature == null
                || !Hashing.constantTimeEquals(Hashing.hmacSha256Hex(secret, rawBody), signature.strip())) {
            log.warn("Rejected a payment webhook with a missing or invalid signature");
            throw new ApiException(ErrorCode.INVALID_WEBHOOK_SIGNATURE, "Invalid signature");
        }
        JsonNode root;
        try {
            root = json.readTree(rawBody);
        } catch (Exception e) {
            throw new ApiException(ErrorCode.MALFORMED_REQUEST, "Webhook body is not JSON");
        }
        String type = root.path("event").asText("unknown");
        JsonNode payment = root.path("payload").path("payment").path("entity");
        String paymentId = payment.path("id").asText(null);
        String eventId = eventIdHeader != null && !eventIdHeader.isBlank() ? eventIdHeader.strip()
                : "sha256:" + Hashing.sha256Hex(rawBody);

        UUID stored = events.insertIfNew(gateway.provider(), eventId, type, paymentId, redact(root));
        if (stored == null) {
            // the provider retried: only an event whose processing failed earlier is applied again
            stored = events.findFailed(gateway.provider(), eventId);
            if (stored == null) {
                return Outcome.DUPLICATE;
            }
        }
        if (!PAYMENT_EVENTS.contains(type) || payment.isMissingNode()) {
            // e.g. refund.processed: refunds are completed manually in M4 (Razorpay refunds API is Phase 2)
            events.markProcessed(stored, clock.instant(), null);
            return Outcome.IGNORED;
        }
        try {
            PaymentStateService.Result result = state.apply(ProviderPayment.fromJson(payment));
            events.markProcessed(stored, clock.instant(),
                    result == PaymentStateService.Result.IGNORED_UNKNOWN_ORDER ? "unknown provider order" : null);
            return Outcome.PROCESSED;
        } catch (RuntimeException e) {
            log.error("Processing payment webhook {} ({}) failed; reconciliation will retry", eventId, type, e);
            events.markProcessed(stored, clock.instant(), e.getClass().getSimpleName() + ": " + e.getMessage());
            return Outcome.FAILED;
        }
    }

    private String redact(JsonNode root) {
        JsonNode copy = root.deepCopy();
        strip(copy);
        return copy.toString();
    }

    private static void strip(JsonNode node) {
        if (node instanceof ObjectNode obj) {
            obj.remove(REDACTED);
            obj.forEach(WebhookService::strip);
        } else if (node.isArray()) {
            node.forEach(WebhookService::strip);
        }
    }
}
