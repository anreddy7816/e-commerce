package com.foodstore.catalog.domain;

import com.foodstore.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A sellable product with its food-label information. Variants (sizes) carry price and SKU.
 * Products are never deleted — archived instead — because past orders refer to them.
 */
@Entity
@Table(name = "products")
public class Product extends BaseEntity {

    public enum Status { DRAFT, ACTIVE, ARCHIVED }

    public enum VegMark { VEG, NON_VEG }

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String slug;

    @Column(name = "short_description")
    private String shortDescription;

    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.DRAFT;

    @Column(nullable = false)
    private boolean featured;

    @Column(name = "hsn_code")
    private String hsnCode;

    @Column(name = "gst_rate")
    private BigDecimal gstRate;

    private String ingredients;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(columnDefinition = "text[]", nullable = false)
    private List<String> allergens = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    private NutritionInfo nutrition;

    @Column(name = "storage_instructions")
    private String storageInstructions;

    @Column(name = "shelf_life_days")
    private Integer shelfLifeDays;

    @Enumerated(EnumType.STRING)
    @Column(name = "veg_mark")
    private VegMark vegMark;

    @Column(name = "manufacturer_name")
    private String manufacturerName;

    @Column(name = "manufacturer_address")
    private String manufacturerAddress;

    @Column(name = "packer_name")
    private String packerName;

    @Column(name = "packer_address")
    private String packerAddress;

    @Column(name = "fssai_license_no")
    private String fssaiLicenseNo;

    @Column(name = "country_of_origin", nullable = false)
    private String countryOfOrigin = "India";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, String> attributes = new LinkedHashMap<>();

    @Column(name = "seo_title")
    private String seoTitle;

    @Column(name = "seo_description")
    private String seoDescription;

    @Column(name = "avg_rating", insertable = false, updatable = false)
    private BigDecimal avgRating;

    @Column(name = "review_count", insertable = false, updatable = false)
    private int reviewCount;

    @Column(name = "published_at")
    private Instant publishedAt;

    protected Product() {
    }

    public Product(UUID categoryId, String name, String slug) {
        this.categoryId = categoryId;
        this.name = name;
        this.slug = slug;
    }

    /** All editable details in one call (admin form). Status is changed separately. */
    public void update(ProductDetails d) {
        this.categoryId = d.categoryId();
        this.name = d.name();
        this.slug = d.slug();
        this.shortDescription = d.shortDescription();
        this.description = d.description();
        this.featured = d.featured();
        this.hsnCode = d.hsnCode();
        this.gstRate = d.gstRate();
        this.ingredients = d.ingredients();
        this.allergens = d.allergens() == null ? new ArrayList<>() : new ArrayList<>(d.allergens());
        this.nutrition = d.nutrition();
        this.storageInstructions = d.storageInstructions();
        this.shelfLifeDays = d.shelfLifeDays();
        this.vegMark = d.vegMark();
        this.manufacturerName = d.manufacturerName();
        this.manufacturerAddress = d.manufacturerAddress();
        this.packerName = d.packerName();
        this.packerAddress = d.packerAddress();
        this.fssaiLicenseNo = d.fssaiLicenseNo();
        this.countryOfOrigin = d.countryOfOrigin() == null ? "India" : d.countryOfOrigin();
        this.attributes = d.attributes() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(d.attributes());
        this.seoTitle = d.seoTitle();
        this.seoDescription = d.seoDescription();
    }

    public void changeStatus(Status next, Instant now) {
        if (next == Status.ACTIVE && publishedAt == null) {
            publishedAt = now;
        }
        this.status = next;
    }

    /** Fields printed on food labels that must be filled before a product can be published. */
    public List<String> missingLabelFields(boolean requireFssai) {
        List<String> missing = new ArrayList<>();
        if (isBlank(ingredients)) {
            missing.add("ingredients");
        }
        if (isBlank(manufacturerName)) {
            missing.add("manufacturerName");
        }
        if (isBlank(manufacturerAddress)) {
            missing.add("manufacturerAddress");
        }
        if (vegMark == null) {
            missing.add("vegMark");
        }
        if (requireFssai && isBlank(fssaiLicenseNo)) {
            missing.add("fssaiLicenseNo");
        }
        return missing;
    }

    public Map<String, Object> auditSnapshot() {
        Map<String, Object> m = new HashMap<>();
        m.put("name", name);
        m.put("slug", slug);
        m.put("status", status.name());
        m.put("categoryId", categoryId.toString());
        m.put("gstRate", gstRate == null ? null : gstRate.toPlainString());
        m.put("hsnCode", hsnCode);
        m.put("fssaiLicenseNo", fssaiLicenseNo);
        return m;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public String getName() {
        return name;
    }

    public String getSlug() {
        return slug;
    }

    public String getShortDescription() {
        return shortDescription;
    }

    public String getDescription() {
        return description;
    }

    public Status getStatus() {
        return status;
    }

    public boolean isFeatured() {
        return featured;
    }

    public String getHsnCode() {
        return hsnCode;
    }

    public BigDecimal getGstRate() {
        return gstRate;
    }

    public String getIngredients() {
        return ingredients;
    }

    public List<String> getAllergens() {
        return List.copyOf(allergens);
    }

    public NutritionInfo getNutrition() {
        return nutrition;
    }

    public String getStorageInstructions() {
        return storageInstructions;
    }

    public Integer getShelfLifeDays() {
        return shelfLifeDays;
    }

    public VegMark getVegMark() {
        return vegMark;
    }

    public String getManufacturerName() {
        return manufacturerName;
    }

    public String getManufacturerAddress() {
        return manufacturerAddress;
    }

    public String getPackerName() {
        return packerName;
    }

    public String getPackerAddress() {
        return packerAddress;
    }

    public String getFssaiLicenseNo() {
        return fssaiLicenseNo;
    }

    public String getCountryOfOrigin() {
        return countryOfOrigin;
    }

    public Map<String, String> getAttributes() {
        return Map.copyOf(attributes);
    }

    public String getSeoTitle() {
        return seoTitle;
    }

    public String getSeoDescription() {
        return seoDescription;
    }

    public BigDecimal getAvgRating() {
        return avgRating;
    }

    public int getReviewCount() {
        return reviewCount;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }
}
