package com.foodstore.notification.domain;

import com.foodstore.common.persistence.Uuids;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A customer message written in the same transaction as the change it announces (transactional outbox,
 * ADR-15) and sent later by the dispatcher, with retries.
 */
@Entity
@Table(name = "notification_outbox")
public class OutboxMessage {

    public enum Channel { EMAIL, SMS, WHATSAPP }

    /** HELD: queued but waiting for an event (e.g. payment) before it may be sent. */
    public enum Status { HELD, PENDING, SENT, FAILED, DEAD }

    /** Payload keys holding secrets (e.g. a guest order link token): removed once the message is done. */
    public static final String SECRET_PREFIX = "secret.";

    @Id
    private UUID id = Uuids.v7();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Channel channel;

    @Column(nullable = false)
    private String template;

    @Column(nullable = false)
    private String recipient;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.PENDING;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "dedupe_key", nullable = false, updatable = false)
    private String dedupeKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected OutboxMessage() {
    }

    public OutboxMessage(Channel channel, String template, String recipient, Map<String, Object> payload,
                         String dedupeKey, Instant now) {
        this.channel = channel;
        this.template = template;
        this.recipient = recipient;
        this.payload = new HashMap<>(payload);
        this.dedupeKey = dedupeKey;
        this.nextAttemptAt = now;
    }

    public void hold() {
        status = Status.HELD;
    }

    /** A held message may now be sent. */
    public void release(Instant now) {
        if (status == Status.HELD) {
            status = Status.PENDING;
            nextAttemptAt = now;
        }
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public void markSent(Instant now) {
        status = Status.SENT;
        attempts++;
        sentAt = now;
        lastError = null;
        dropSecrets();
    }

    public void markFailed(String error, Instant now, int maxAttempts) {
        attempts++;
        lastError = error == null ? "unknown error" : error.substring(0, Math.min(error.length(), 1000));
        if (attempts >= maxAttempts) {
            status = Status.DEAD;
            dropSecrets();
        } else {
            status = Status.FAILED;
            // retry after 1, 4, 9, 16 … minutes
            nextAttemptAt = now.plus(Duration.ofMinutes((long) attempts * attempts));
        }
    }

    private void dropSecrets() {
        Map<String, Object> copy = new HashMap<>(payload);
        copy.keySet().removeIf(k -> k.startsWith(SECRET_PREFIX));
        payload = copy;
    }

    public UUID getId() {
        return id;
    }

    public Channel getChannel() {
        return channel;
    }

    public String getTemplate() {
        return template;
    }

    public String getRecipient() {
        return recipient;
    }

    public Map<String, Object> getPayload() {
        return new HashMap<>(payload);
    }

    public Status getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public String getDedupeKey() {
        return dedupeKey;
    }
}
