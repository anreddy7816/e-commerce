package com.foodstore.common.util;

import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import java.util.regex.Pattern;

/** Normalises Indian mobile numbers to E.164 ({@code +91XXXXXXXXXX}). */
public final class PhoneNumbers {

    private static final Pattern INDIAN_MOBILE = Pattern.compile("^[6-9][0-9]{9}$");

    private PhoneNumbers() {
    }

    /** Accepts {@code 9876543210}, {@code 09876543210}, {@code +91 98765 43210}, {@code 91-9876543210}. */
    public static String normalize(String input) {
        if (input == null) {
            throw invalid();
        }
        String digits = input.replaceAll("[\\s()-]", "");
        if (digits.startsWith("+91")) {
            digits = digits.substring(3);
        } else if (digits.length() == 12 && digits.startsWith("91")) {
            digits = digits.substring(2);
        } else if (digits.length() == 11 && digits.startsWith("0")) {
            digits = digits.substring(1);
        }
        if (!INDIAN_MOBILE.matcher(digits).matches()) {
            throw invalid();
        }
        return "+91" + digits;
    }

    public static boolean isValid(String input) {
        try {
            normalize(input);
            return true;
        } catch (ApiException e) {
            return false;
        }
    }

    private static ApiException invalid() {
        return new ApiException(ErrorCode.VALIDATION_FAILED, "Enter a valid 10-digit Indian mobile number");
    }
}
