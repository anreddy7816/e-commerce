package com.foodstore.common.money;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** INR amounts: BigDecimal, 2 decimals, HALF_UP rounding at each line (see ADR-04). */
public final class Money {

    public static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private Money() {
    }

    public static BigDecimal of(String value) {
        return round(new BigDecimal(value));
    }

    public static BigDecimal round(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    public static BigDecimal times(BigDecimal amount, int qty) {
        return round(amount.multiply(BigDecimal.valueOf(qty)));
    }

    /** {@code amount × percent / 100}, rounded. */
    public static BigDecimal percentOf(BigDecimal amount, BigDecimal percent) {
        return round(amount.multiply(percent).divide(HUNDRED, 10, RoundingMode.HALF_UP));
    }

    /** Taxable value inside a GST-inclusive amount: {@code gross × 100 / (100 + rate)}, rounded. */
    public static BigDecimal taxableFromInclusive(BigDecimal gross, BigDecimal ratePercent) {
        return round(gross.multiply(HUNDRED).divide(HUNDRED.add(ratePercent), 10, RoundingMode.HALF_UP));
    }

    /** Amount in paise for payment gateways (exact; throws if more than 2 decimals). */
    public static long toPaise(BigDecimal rupees) {
        return rupees.movePointRight(2).longValueExact();
    }

    public static BigDecimal min(BigDecimal a, BigDecimal b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    public static boolean isPositive(BigDecimal a) {
        return a != null && a.signum() > 0;
    }
}
