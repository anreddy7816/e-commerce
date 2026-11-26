package com.foodstore.catalog.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Editable product fields, already validated and normalised by the application service. */
public record ProductDetails(
        UUID categoryId,
        String name,
        String slug,
        String shortDescription,
        String description,
        boolean featured,
        String hsnCode,
        BigDecimal gstRate,
        String ingredients,
        List<String> allergens,
        NutritionInfo nutrition,
        String storageInstructions,
        Integer shelfLifeDays,
        Product.VegMark vegMark,
        String manufacturerName,
        String manufacturerAddress,
        String packerName,
        String packerAddress,
        String fssaiLicenseNo,
        String countryOfOrigin,
        Map<String, String> attributes,
        String seoTitle,
        String seoDescription) {
}
