package com.foodstore.common.idempotency;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code Idempotency-Key} support for unsafe requests that must not run twice (placing an order).
 * <p>
 * The key row is inserted inside the business transaction. A concurrent request with the same key blocks on
 * the unique index until the first one finishes: if that committed, the second gets the stored response; if
 * it rolled back (e.g. out of stock), the second runs normally. Failed requests therefore don't burn the key.
 */
@Service
public class IdempotencyService {

    public static final Duration RETENTION = Duration.ofHours(24);
    private static final Pattern KEY = Pattern.compile("^[A-Za-z0-9_-]{8,100}$");

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    public IdempotencyService(JdbcTemplate jdbc, ObjectMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /** A response stored by an earlier request with the same key. */
    public record Stored(int status, JsonNode body) {
    }

    public static String requireValidKey(String key) {
        if (key == null || key.isBlank()) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REQUIRED,
                    "Send a unique Idempotency-Key header (e.g. a UUID) with this request");
        }
        if (!KEY.matcher(key).matches()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Idempotency-Key must be 8–100 letters, digits, '-' or '_'");
        }
        return key;
    }

    /**
     * Claims the key for this request. Returns the earlier response when the same request was already
     * processed; throws {@code IDEMPOTENCY_KEY_REUSED} when the key was used for a different request or caller.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Stored> begin(String scope, String key, String ownerRef, String requestHash) {
        int inserted = jdbc.update("""
                INSERT INTO idempotency_keys (scope, idem_key, owner_ref, request_hash, expires_at)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT (scope, idem_key) DO NOTHING
                """, scope, key, ownerRef, requestHash, Timestamp.from(clock.instant().plus(RETENTION)));
        if (inserted == 1) {
            return Optional.empty();
        }
        List<Stored> rows = jdbc.query("""
                SELECT owner_ref, request_hash, response_status, response_body::text AS body
                FROM idempotency_keys WHERE scope = ? AND idem_key = ?
                """, (rs, i) -> {
            if (!ownerRef.equals(rs.getString("owner_ref")) || !requestHash.equals(rs.getString("request_hash"))) {
                throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                        "This Idempotency-Key was already used for a different request");
            }
            try {
                return new Stored(rs.getInt("response_status"), json.readTree(rs.getString("body")));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }, scope, key);
        if (rows.isEmpty()) {
            // the other request rolled back between our insert attempt and the select: very unlikely, ask to retry
            throw new ApiException(ErrorCode.CONCURRENT_MODIFICATION, "Please retry the request");
        }
        return Optional.of(rows.get(0));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void complete(String scope, String key, int status, Object body) {
        try {
            jdbc.update("UPDATE idempotency_keys SET response_status = ?, response_body = ?::jsonb "
                    + "WHERE scope = ? AND idem_key = ?", status, json.writeValueAsString(body), scope, key);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    @Transactional
    public int deleteExpired() {
        return jdbc.update("DELETE FROM idempotency_keys WHERE expires_at < ?", Timestamp.from(clock.instant()));
    }
}
