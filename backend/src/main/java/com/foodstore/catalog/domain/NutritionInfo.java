package com.foodstore.catalog.domain;

import java.util.List;

/**
 * Nutrition table as printed on the label, e.g. basis "per 100 g" with rows Energy 900 kcal, Fat 99.8 g.
 * Values are kept as text exactly as the owner enters them from the label; nothing is computed or inferred.
 */
public record NutritionInfo(String basis, List<Row> rows) {

    public record Row(String name, String value, String unit) {
    }
}
