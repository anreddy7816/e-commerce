package com.foodstore.common.settings;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Owner-configurable business settings stored in {@code store_settings} (JSON values). Every getter has a
 * documented default (a placeholder until the owner confirms it) so the application works out of the box.
 */
@Service
public class StoreSettings {

    public static final String MIN_REMAINING_SHELF_DAYS = "inventory.min_remaining_shelf_days";
    public static final int DEFAULT_MIN_REMAINING_SHELF_DAYS = 30;

    private final JdbcTemplate jdbc;

    public StoreSettings(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public int minRemainingShelfDays() {
        return getInt(MIN_REMAINING_SHELF_DAYS, DEFAULT_MIN_REMAINING_SHELF_DAYS);
    }

    /** ISO 3166-2:IN code of the state the seller ships from (decides CGST+SGST vs IGST). */
    public String sellerStateCode() {
        return getString("seller.state_code", "TS");
    }

    public boolean codEnabled() {
        return getBoolean("cod.enabled", true);
    }

    public BigDecimal codMinOrderValue() {
        return getDecimal("cod.min_order_value", new BigDecimal("199"));
    }

    public BigDecimal codMaxOrderValue() {
        return getDecimal("cod.max_order_value", new BigDecimal("3000"));
    }

    /** GST rate assumed to be included in delivery and COD fees (placeholder, adviser to confirm). */
    public BigDecimal shippingGstRate() {
        return getDecimal("tax.shipping_gst_rate", new BigDecimal("18"));
    }

    /** How long an unpaid online order holds its stock. */
    public int reservationTtlMinutes() {
        return Math.max(1, getInt("order.reservation_ttl_minutes", 15));
    }

    /** Brand name used in customer messages (placeholder until the owner confirms it). */
    public String storeName() {
        return getString("store.name", "Desi Pantry");
    }

    public int getInt(String key, int defaultValue) {
        String v = raw(key);
        try {
            return v == null ? defaultValue : Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public BigDecimal getDecimal(String key, BigDecimal defaultValue) {
        String v = raw(key);
        try {
            return v == null ? defaultValue : new BigDecimal(v.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        String v = raw(key);
        return v == null ? defaultValue : Boolean.parseBoolean(v.trim());
    }

    public String getString(String key, String defaultValue) {
        String v = raw(key);
        return v == null || v.isBlank() ? defaultValue : v;
    }

    /** The JSON value as text ({@code "TS"} → {@code TS}, {@code 30} → {@code 30}). */
    private String raw(String key) {
        List<String> values = jdbc.queryForList(
                "select value #>> '{}' from store_settings where key = ?", String.class, key);
        return values.isEmpty() ? null : values.get(0);
    }
}
