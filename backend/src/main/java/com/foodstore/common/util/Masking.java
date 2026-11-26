package com.foodstore.common.util;

/** Helpers to keep personal data out of logs. Always log through these, never raw values. */
public final class Masking {

    private Masking() {
    }

    /** {@code +919876543210 -> +91******3210}. */
    public static String phone(String phone) {
        if (phone == null || phone.length() < 4) {
            return "****";
        }
        int keep = 4;
        String prefix = phone.startsWith("+91") ? "+91" : "";
        int stars = Math.max(0, phone.length() - prefix.length() - keep);
        return prefix + "*".repeat(stars) + phone.substring(phone.length() - keep);
    }

    /** {@code priya@example.com -> p****@example.com}. */
    public static String email(String email) {
        if (email == null) {
            return "****";
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "****";
        }
        return email.charAt(0) + "****" + email.substring(at);
    }
}
