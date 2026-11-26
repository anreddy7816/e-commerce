package com.foodstore.common.settings;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Owner-configurable business settings stored in {@code store_settings} (JSON values). Every getter has a
 * documented default so the application works before the owner has configured anything.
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

    public int getInt(String key, int defaultValue) {
        List<String> values = jdbc.queryForList(
                "select value #>> '{}' from store_settings where key = ?", String.class, key);
        if (values.isEmpty() || values.get(0) == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(values.get(0).trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
