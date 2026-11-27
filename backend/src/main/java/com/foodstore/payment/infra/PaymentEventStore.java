package com.foodstore.payment.infra;

import com.foodstore.common.persistence.Uuids;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Append-only log of authenticated webhook deliveries; the unique (provider, event id) key dedupes them. */
@Repository
public class PaymentEventStore {

    private final JdbcTemplate jdbc;

    public PaymentEventStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return the new row id, or null when this event was already received (duplicate delivery) */
    public UUID insertIfNew(String provider, String eventId, String eventType, String providerPaymentId,
                            String redactedPayloadJson) {
        UUID id = Uuids.v7();
        int n = jdbc.update("""
                INSERT INTO payment_events (id, provider, provider_event_id, event_type, provider_payment_id, payload)
                VALUES (?, ?, ?, ?, ?, ?::jsonb) ON CONFLICT (provider, provider_event_id) DO NOTHING
                """, id, provider, eventId, eventType, providerPaymentId, redactedPayloadJson);
        return n == 1 ? id : null;
    }

    /** A stored event whose processing failed, so a redelivery may try again. */
    public UUID findFailed(String provider, String eventId) {
        return jdbc.query("SELECT id FROM payment_events WHERE provider = ? AND provider_event_id = ? "
                        + "AND processing_error IS NOT NULL AND processing_error <> 'unknown provider order'",
                (rs, i) -> rs.getObject("id", UUID.class), provider, eventId).stream().findFirst().orElse(null);
    }

    public void markProcessed(UUID id, Instant at, String error) {
        jdbc.update("UPDATE payment_events SET processed_at = ?, processing_error = ? WHERE id = ?",
                Timestamp.from(at), error == null ? null : error.substring(0, Math.min(error.length(), 1000)), id);
    }
}
