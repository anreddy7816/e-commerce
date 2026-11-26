package com.foodstore.catalog.application;

import com.foodstore.catalog.application.CatalogViews.FoodInfo;
import com.foodstore.catalog.application.CatalogViews.ImageView;
import com.foodstore.catalog.application.CatalogViews.ProductAdminSummary;
import com.foodstore.catalog.application.CatalogViews.ProductAdminView;
import com.foodstore.catalog.application.CatalogViews.VariantView;
import com.foodstore.catalog.domain.NutritionInfo;
import com.foodstore.catalog.domain.Product;
import com.foodstore.catalog.domain.ProductDetails;
import com.foodstore.catalog.domain.ProductImage;
import com.foodstore.catalog.domain.ProductVariant;
import com.foodstore.catalog.infra.CatalogSearchRepository;
import com.foodstore.catalog.infra.CategoryRepository;
import com.foodstore.catalog.infra.ProductImageRepository;
import com.foodstore.catalog.infra.ProductRepository;
import com.foodstore.catalog.infra.ProductVariantRepository;
import com.foodstore.common.audit.AuditService;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.storage.ObjectStorage;
import com.foodstore.common.util.Slugs;
import com.foodstore.common.web.PageResponse;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.foodstore.catalog.application.CategoryService.checkVersion;
import static com.foodstore.catalog.application.CategoryService.trim;

/** Admin product, variant and price management. Every change is audited. */
@Service
public class ProductAdminService {

    private static final Pattern SKU = Pattern.compile("^[A-Z0-9][A-Z0-9_-]{1,39}$");

    private final ProductRepository products;
    private final ProductVariantRepository variants;
    private final ProductImageRepository images;
    private final CategoryRepository categories;
    private final CatalogSearchRepository search;
    private final AuditService audit;
    private final ObjectStorage storage;
    private final Clock clock;
    private final boolean requireFssai;

    public ProductAdminService(ProductRepository products, ProductVariantRepository variants,
                               ProductImageRepository images, CategoryRepository categories,
                               CatalogSearchRepository search, AuditService audit, ObjectStorage storage, Clock clock,
                               @Value("${app.catalog.require-fssai-to-publish:true}") boolean requireFssai) {
        this.products = products;
        this.variants = variants;
        this.images = images;
        this.categories = categories;
        this.search = search;
        this.audit = audit;
        this.storage = storage;
        this.clock = clock;
        this.requireFssai = requireFssai;
    }

    public record ProductInput(UUID categoryId, String name, String slug, String shortDescription, String description,
                               boolean featured, String hsnCode, BigDecimal gstRate, String ingredients,
                               List<String> allergens, NutritionInfo nutrition, String storageInstructions,
                               Integer shelfLifeDays, Product.VegMark vegMark, String manufacturerName,
                               String manufacturerAddress, String packerName, String packerAddress,
                               String fssaiLicenseNo, String countryOfOrigin, Map<String, String> attributes,
                               String seoTitle, String seoDescription) {
    }

    public record VariantInput(String sku, String name, BigDecimal netQuantityValue, ProductVariant.Unit unit,
                               BigDecimal mrp, BigDecimal price, int weightGrams, BigDecimal lengthCm,
                               BigDecimal widthCm, BigDecimal heightCm, Integer lowStockThreshold,
                               ProductVariant.Status status, int sortOrder) {
    }

    // ------------------------------------------------------------------ queries

    @Transactional(readOnly = true)
    public PageResponse<ProductAdminSummary> list(String q, Product.Status status, UUID categoryId, int page, int size) {
        var result = products.adminSearch(trim(q), status, categoryId,
                PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "updatedAt").and(Sort.by("id"))));
        List<UUID> ids = result.getContent().stream().map(Product::getId).toList();
        Map<UUID, List<ProductVariant>> variantsByProduct = variants.findByProductIdInOrderBySortOrderAscCreatedAtAsc(ids)
                .stream().collect(Collectors.groupingBy(ProductVariant::getProductId));
        return PageResponse.of(result, p -> {
            List<ProductVariant> vs = variantsByProduct.getOrDefault(p.getId(), List.of());
            BigDecimal priceFrom = vs.stream().filter(v -> v.getStatus() == ProductVariant.Status.ACTIVE)
                    .map(ProductVariant::getPrice).min(Comparator.naturalOrder()).orElse(null);
            String thumb = images.findByProductIdOrderBySortOrderAscCreatedAtAsc(p.getId()).stream().findFirst()
                    .map(i -> storage.publicUrl(i.getThumbKey())).orElse(null);
            return new ProductAdminSummary(p.getId(), p.getName(), p.getSlug(), p.getStatus().name(),
                    p.getCategoryId(), vs.size(), priceFrom, thumb, p.getUpdatedAt());
        });
    }

    @Transactional(readOnly = true)
    public ProductAdminView get(UUID id) {
        return view(find(id));
    }

    // ------------------------------------------------------------------ products

    @Transactional
    public ProductAdminView create(ProductInput input, List<VariantInput> initialVariants) {
        requireCategory(input.categoryId());
        String slug = resolveSlug(input.slug(), input.name(), null);
        Product product = new Product(input.categoryId(), input.name().strip(), slug);
        product.update(details(input, slug));
        products.save(product);
        audit.record("PRODUCT_CREATED", "PRODUCT", product.getId(), null, product.auditSnapshot());
        if (initialVariants != null) {
            for (VariantInput v : initialVariants) {
                addVariant(product.getId(), v);
            }
        }
        return view(product);
    }

    @Transactional
    public ProductAdminView update(UUID id, long expectedVersion, ProductInput input) {
        Product product = find(id);
        checkVersion(product.getVersion(), expectedVersion);
        requireCategory(input.categoryId());
        Map<String, Object> before = product.auditSnapshot();
        String slug = resolveSlug(input.slug(), input.name(), id);
        product.update(details(input, slug));
        products.flush();
        audit.record("PRODUCT_UPDATED", "PRODUCT", id, before, product.auditSnapshot());
        return view(product);
    }

    /**
     * DRAFT → ACTIVE (publish, only when complete), ACTIVE ↔ DRAFT (unpublish), any → ARCHIVED, ARCHIVED → DRAFT.
     */
    @Transactional
    public ProductAdminView changeStatus(UUID id, Product.Status next) {
        Product product = find(id);
        Product.Status current = product.getStatus();
        if (current == next) {
            return view(product);
        }
        if (current == Product.Status.ARCHIVED && next == Product.Status.ACTIVE) {
            throw new ApiException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Restore an archived product to draft before publishing it again");
        }
        if (next == Product.Status.ACTIVE) {
            List<String> blockers = publishBlockers(product);
            if (!blockers.isEmpty()) {
                throw new ApiException(ErrorCode.PRODUCT_NOT_PUBLISHABLE,
                        "Complete these before publishing: " + String.join(", ", blockers));
            }
        }
        Map<String, Object> before = product.auditSnapshot();
        product.changeStatus(next, clock.instant());
        products.flush();
        audit.record("PRODUCT_STATUS_CHANGED", "PRODUCT", id, before, product.auditSnapshot());
        return view(product);
    }

    // ------------------------------------------------------------------ variants

    @Transactional
    public VariantView addVariant(UUID productId, VariantInput input) {
        find(productId);
        String sku = normalizeSku(input.sku());
        if (variants.existsBySku(sku)) {
            throw new ApiException(ErrorCode.SKU_ALREADY_EXISTS, "SKU " + sku + " is already used");
        }
        ProductVariant variant = new ProductVariant(productId);
        apply(variant, sku, input, ProductVariant.Status.ACTIVE);
        variants.save(variant);
        audit.record("VARIANT_CREATED", "PRODUCT_VARIANT", variant.getId(), null, variant.auditSnapshot());
        return variantView(variant, 0);
    }

    @Transactional
    public VariantView updateVariant(UUID variantId, long expectedVersion, VariantInput input) {
        ProductVariant variant = variants.findById(variantId).orElseThrow(ApiException::notFound);
        checkVersion(variant.getVersion(), expectedVersion);
        String sku = normalizeSku(input.sku());
        if (variants.existsBySkuAndIdNot(sku, variantId)) {
            throw new ApiException(ErrorCode.SKU_ALREADY_EXISTS, "SKU " + sku + " is already used");
        }
        Map<String, Object> before = variant.auditSnapshot();
        Product product = find(variant.getProductId());
        boolean deactivating = variant.getStatus() == ProductVariant.Status.ACTIVE
                && input.status() == ProductVariant.Status.INACTIVE;
        if (deactivating && product.getStatus() == Product.Status.ACTIVE
                && variants.countByProductIdAndStatus(product.getId(), ProductVariant.Status.ACTIVE) <= 1) {
            throw new ApiException(ErrorCode.INVALID_STATE_TRANSITION,
                    "A published product needs at least one active variant. Unpublish the product first.");
        }
        apply(variant, sku, input, variant.getStatus());
        variants.flush();
        audit.record("VARIANT_UPDATED", "PRODUCT_VARIANT", variantId, before, variant.auditSnapshot());
        int available = search.availability(List.of(variantId)).getOrDefault(variantId, 0);
        return variantView(variant, available);
    }

    // ------------------------------------------------------------------ helpers

    private List<String> publishBlockers(Product product) {
        List<String> blockers = new ArrayList<>(product.missingLabelFields(requireFssai));
        if (product.getGstRate() == null) {
            blockers.add("gstRate");
        }
        if (product.getHsnCode() == null) {
            blockers.add("hsnCode");
        }
        if (variants.countByProductIdAndStatus(product.getId(), ProductVariant.Status.ACTIVE) == 0) {
            blockers.add("at least one active variant");
        }
        categories.findById(product.getCategoryId())
                .filter(c -> c.getStatus() == com.foodstore.catalog.domain.Category.Status.ACTIVE)
                .orElseGet(() -> {
                    blockers.add("an active category");
                    return null;
                });
        return blockers;
    }

    private void apply(ProductVariant variant, String sku, VariantInput in, ProductVariant.Status defaultStatus) {
        BigDecimal mrp = money(in.mrp(), "mrp");
        BigDecimal price = money(in.price(), "price");
        if (price.compareTo(mrp) > 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Selling price can't be higher than MRP");
        }
        variant.update(sku, in.name().strip(), in.netQuantityValue(), in.unit(), mrp, price, in.weightGrams(),
                in.lengthCm(), in.widthCm(), in.heightCm(),
                in.lowStockThreshold() == null ? 5 : in.lowStockThreshold(),
                in.status() == null ? defaultStatus : in.status(), in.sortOrder());
    }

    private static BigDecimal money(BigDecimal value, String field) {
        if (value == null || value.signum() <= 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, field + " must be greater than 0");
        }
        if (value.scale() > 2 && value.stripTrailingZeros().scale() > 2) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, field + " can have at most 2 decimal places");
        }
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }

    private static String normalizeSku(String raw) {
        String sku = raw == null ? "" : raw.strip().toUpperCase(Locale.ROOT);
        if (!SKU.matcher(sku).matches()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                    "SKU must be 2–40 characters: letters, digits, '-' or '_'");
        }
        return sku;
    }

    private ProductDetails details(ProductInput in, String slug) {
        List<String> allergens = in.allergens() == null ? List.of() : in.allergens().stream()
                .filter(a -> a != null && !a.isBlank()).map(String::strip).distinct().toList();
        return new ProductDetails(in.categoryId(), in.name().strip(), slug, trim(in.shortDescription()),
                trim(in.description()), in.featured(), trim(in.hsnCode()), in.gstRate(), trim(in.ingredients()),
                allergens, in.nutrition(), trim(in.storageInstructions()), in.shelfLifeDays(), in.vegMark(),
                trim(in.manufacturerName()), trim(in.manufacturerAddress()), trim(in.packerName()),
                trim(in.packerAddress()), trim(in.fssaiLicenseNo()), trim(in.countryOfOrigin()), in.attributes(),
                trim(in.seoTitle()), trim(in.seoDescription()));
    }

    private void requireCategory(UUID categoryId) {
        if (categoryId == null || !categories.existsById(categoryId)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Category not found");
        }
    }

    private String resolveSlug(String requested, String name, UUID selfId) {
        if (requested == null || requested.isBlank()) {
            return Slugs.unique(Slugs.from(name), s -> selfId == null
                    ? products.existsBySlug(s) : products.existsBySlugAndIdNot(s, selfId));
        }
        String slug = requested.strip();
        if (!Slugs.isValid(slug)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                    "Slug may contain only lowercase letters, digits and single hyphens");
        }
        if (selfId == null ? products.existsBySlug(slug) : products.existsBySlugAndIdNot(slug, selfId)) {
            throw new ApiException(ErrorCode.SLUG_ALREADY_EXISTS, "Another product already uses this slug");
        }
        return slug;
    }

    private Product find(UUID id) {
        return products.findById(id).orElseThrow(ApiException::notFound);
    }

    private ProductAdminView view(Product p) {
        List<ProductVariant> vs = variants.findByProductIdOrderBySortOrderAscCreatedAtAsc(p.getId());
        Map<UUID, Integer> stock = search.availability(vs.stream().map(ProductVariant::getId).toList());
        List<ImageView> imgs = images.findByProductIdOrderBySortOrderAscCreatedAtAsc(p.getId()).stream()
                .map(this::imageView).toList();
        return new ProductAdminView(p.getId(), p.getCategoryId(), p.getName(), p.getSlug(), p.getShortDescription(),
                p.getDescription(), p.getStatus().name(), p.isFeatured(), p.getHsnCode(), p.getGstRate(),
                foodInfo(p), p.getAttributes(), p.getSeoTitle(), p.getSeoDescription(), p.getPublishedAt(),
                p.getUpdatedAt(), p.getVersion() == null ? 0 : p.getVersion(),
                vs.stream().map(v -> variantView(v, stock.getOrDefault(v.getId(), 0))).toList(), imgs,
                p.getStatus() == Product.Status.ACTIVE ? List.of() : publishBlockers(p));
    }

    static FoodInfo foodInfo(Product p) {
        return new FoodInfo(p.getIngredients(), p.getAllergens(), p.getNutrition(), p.getStorageInstructions(),
                p.getShelfLifeDays(), p.getVegMark() == null ? null : p.getVegMark().name(), p.getManufacturerName(),
                p.getManufacturerAddress(), p.getPackerName(), p.getPackerAddress(), p.getFssaiLicenseNo(),
                p.getCountryOfOrigin());
    }

    static VariantView variantView(ProductVariant v, int available) {
        return new VariantView(v.getId(), v.getSku(), v.getName(), v.getNetQuantityValue(),
                v.getNetQuantityUnit().name(), v.getMrp(), v.getPrice(), v.getWeightGrams(), v.getLengthCm(),
                v.getWidthCm(), v.getHeightCm(), v.getLowStockThreshold(), v.getStatus().name(), v.getSortOrder(),
                available, v.getVersion() == null ? 0 : v.getVersion());
    }

    ImageView imageView(ProductImage i) {
        return new ImageView(i.getId(), i.getVariantId(), storage.publicUrl(i.getStorageKey()),
                storage.publicUrl(i.getThumbKey()), i.getAltText(), i.getWidth(), i.getHeight(), i.getSortOrder());
    }
}
