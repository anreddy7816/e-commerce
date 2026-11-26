package com.foodstore.catalog.application;

import com.foodstore.catalog.domain.NutritionInfo;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Read models returned by the catalog services (controllers map these to their response DTOs). */
public final class CatalogViews {

    private CatalogViews() {
    }

    public record VariantView(UUID id, String sku, String name, BigDecimal netQuantityValue, String netQuantityUnit,
                              BigDecimal mrp, BigDecimal price, int weightGrams, BigDecimal lengthCm,
                              BigDecimal widthCm, BigDecimal heightCm, int lowStockThreshold, String status,
                              int sortOrder, int availableQty, long version) {
    }

    public record ImageView(UUID id, UUID variantId, String url, String thumbUrl, String altText, int width,
                            int height, int sortOrder) {
    }

    public record FoodInfo(String ingredients, List<String> allergens, NutritionInfo nutrition,
                           String storageInstructions, Integer shelfLifeDays, String vegMark,
                           String manufacturerName, String manufacturerAddress, String packerName,
                           String packerAddress, String fssaiLicenseNo, String countryOfOrigin) {
    }

    public record ProductAdminView(UUID id, UUID categoryId, String name, String slug, String shortDescription,
                                   String description, String status, boolean featured, String hsnCode,
                                   BigDecimal gstRate, FoodInfo food, Map<String, String> attributes,
                                   String seoTitle, String seoDescription, Instant publishedAt,
                                   Instant updatedAt, long version, List<VariantView> variants,
                                   List<ImageView> images, List<String> publishBlockers) {
    }

    public record ProductAdminSummary(UUID id, String name, String slug, String status, UUID categoryId,
                                      int variantCount, BigDecimal priceFrom, String thumbUrl, Instant updatedAt) {
    }
}
