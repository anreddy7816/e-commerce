package com.foodstore.auth.application;

import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import java.util.Locale;
import java.util.Set;

/**
 * Length-based policy (NIST SP 800-63B style): 8–128 characters, not a trivially common password, not the
 * user's own email/phone. No composition rules.
 */
final class PasswordPolicy {

    private static final Set<String> COMMON = Set.of(
            "password", "password1", "password123", "12345678", "123456789", "1234567890", "qwerty123",
            "iloveyou", "11111111", "00000000", "abcd1234", "admin123", "welcome1", "letmein1");

    private PasswordPolicy() {
    }

    static void check(String password, String... personalValues) {
        if (password == null || password.length() < 8 || password.length() > 128) {
            throw new ApiException(ErrorCode.WEAK_PASSWORD, "Password must be 8–128 characters long");
        }
        String lower = password.toLowerCase(Locale.ROOT);
        if (COMMON.contains(lower) || lower.chars().distinct().count() < 3) {
            throw new ApiException(ErrorCode.WEAK_PASSWORD, "This password is too easy to guess");
        }
        for (String v : personalValues) {
            if (v != null && !v.isBlank() && lower.contains(v.toLowerCase(Locale.ROOT))) {
                throw new ApiException(ErrorCode.WEAK_PASSWORD, "Password must not contain your email or phone");
            }
        }
    }
}
