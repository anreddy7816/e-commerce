package com.foodstore.payment.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code app.payments.*}. Secrets come from environment variables only (see /.env.example).
 *
 * @param provider      {@code razorpay} or {@code mock} (mock is never loaded in the prod profile)
 * @param keyId         Razorpay key id ({@code rzp_test_…} outside production)
 * @param keySecret     Razorpay key secret
 * @param webhookSecret secret configured on the Razorpay webhook (not the key secret)
 * @param baseUrl       Razorpay API base URL
 */
@ConfigurationProperties(prefix = "app.payments")
public record PaymentProperties(String provider, String keyId, String keySecret, String webhookSecret,
                                String baseUrl, Duration connectTimeout, Duration readTimeout) {

    public PaymentProperties {
        provider = provider == null || provider.isBlank() ? "mock" : provider;
        baseUrl = baseUrl == null || baseUrl.isBlank() ? "https://api.razorpay.com" : baseUrl;
        connectTimeout = connectTimeout == null ? Duration.ofSeconds(5) : connectTimeout;
        readTimeout = readTimeout == null ? Duration.ofSeconds(15) : readTimeout;
    }
}
