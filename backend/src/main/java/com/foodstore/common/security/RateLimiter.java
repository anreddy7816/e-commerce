package com.foodstore.common.security;

import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/**
 * In-memory token-bucket rate limiting (Bucket4j). Suitable for a single backend instance; a shared store
 * (Redis) is needed before running more than one instance — see PROGRESS.md known limitations.
 */
@Component
public class RateLimiter {

    /** Named limits: capacity requests per window, refilled gradually. */
    public enum Limit {
        LOGIN_PER_IP(20, Duration.ofMinutes(15)),
        LOGIN_PER_IDENTIFIER(10, Duration.ofMinutes(15)),
        REGISTER_PER_IP(10, Duration.ofHours(1)),
        OTP_REQUEST_PER_PHONE(3, Duration.ofMinutes(15)),
        OTP_REQUEST_PER_IP(10, Duration.ofHours(1)),
        OTP_VERIFY_PER_IP(30, Duration.ofMinutes(15)),
        REFRESH_PER_IP(60, Duration.ofMinutes(15)),
        PLACE_ORDER_PER_IP(30, Duration.ofMinutes(15)),
        PAYMENT_PER_IP(60, Duration.ofMinutes(15));

        final int capacity;
        final Duration window;

        Limit(int capacity, Duration window) {
            this.capacity = capacity;
            this.window = window;
        }
    }

    private final Cache<String, Bucket> buckets = Caffeine.newBuilder()
            .expireAfterAccess(2, TimeUnit.HOURS)
            .maximumSize(200_000)
            .build();

    /** Consumes one token or throws {@code 429 RATE_LIMITED} with a {@code Retry-After} header. */
    public void consume(Limit limit, String key) {
        Bucket bucket = buckets.get(limit.name() + ':' + key, k -> newBucket(limit));
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        if (!probe.isConsumed()) {
            long retryAfter = Math.max(1, TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()));
            throw new ApiException(ErrorCode.RATE_LIMITED, "Too many attempts. Try again later.", retryAfter);
        }
    }

    /** For tests only. */
    public void reset() {
        buckets.invalidateAll();
    }

    private static Bucket newBucket(Limit limit) {
        return Bucket.builder()
                .addLimit(Bandwidth.builder().capacity(limit.capacity)
                        .refillGreedy(limit.capacity, limit.window).build())
                .build();
    }
}
