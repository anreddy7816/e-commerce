package com.foodstore.common.security;

import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Security settings ({@code app.security.*}). Secrets come from environment variables only.
 *
 * @param issuer                 JWT {@code iss}; must differ per environment
 * @param jwtPrivateKey          PKCS#8 PEM RSA private key; blank = ephemeral key (dev/test only)
 * @param jwtPublicKey           X.509 PEM RSA public key matching the private key
 * @param requireConfiguredKeys  fail at startup if keys/peppers are missing (true in prod)
 * @param cookieSecure           set the {@code Secure} flag on auth cookies (false only for local http)
 */
@Validated
@ConfigurationProperties(prefix = "app.security")
public record SecurityProperties(
        @NotBlank String issuer,
        String jwtPrivateKey,
        String jwtPublicKey,
        boolean requireConfiguredKeys,
        boolean cookieSecure,
        Duration accessTokenTtl,
        Duration refreshTokenTtl,
        Duration adminRefreshTokenTtl,
        String otpPepper,
        Duration otpTtl,
        int otpMaxAttempts,
        int loginMaxFailures,
        Duration lockoutDuration) {

    public SecurityProperties {
        accessTokenTtl = accessTokenTtl == null ? Duration.ofMinutes(15) : accessTokenTtl;
        refreshTokenTtl = refreshTokenTtl == null ? Duration.ofDays(30) : refreshTokenTtl;
        adminRefreshTokenTtl = adminRefreshTokenTtl == null ? Duration.ofHours(12) : adminRefreshTokenTtl;
        otpTtl = otpTtl == null ? Duration.ofMinutes(5) : otpTtl;
        otpMaxAttempts = otpMaxAttempts <= 0 ? 5 : otpMaxAttempts;
        loginMaxFailures = loginMaxFailures <= 0 ? 5 : loginMaxFailures;
        lockoutDuration = lockoutDuration == null ? Duration.ofMinutes(15) : lockoutDuration;
    }
}
