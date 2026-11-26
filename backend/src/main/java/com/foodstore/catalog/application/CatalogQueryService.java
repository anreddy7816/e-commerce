package com.foodstore.catalog.application;

import com.foodstore.catalog.application.CatalogViews.FoodInfo;
import com.foodstore.catalog.application.CatalogViews.ImageView;
import com.foodstore.catalog.application.CategoryService.CategoryView;
import com.foodstore.catalog.domain.Product;
import com.foodstore.catalog.domain.ProductVariant;
import com.foodstore.catalog.infra.CatalogSearchRepository;
import com.foodstore.catalog.infra.ProductImageRepository;
import com.foodstore.catalog.infra.ProductRepository;
import com.foodstore.catalog.infra.ProductVariantRepository;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.storage.ObjectStorage;
import com.foodstore.common.web.PageResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Public storefront reads: listing/search and product pages. Only ACTIVE products are visible. */
@Service
public class CatalogQueryService {

    /** Storefront sort options (API values are the lowercase names). */
    public enum ProductSort { RELEVANCE, PRICE_ASC, PRICE_DESC, NEWEST, RATING }

    private final CatalogSearchRepository search;
    private final ProductRepository products;
    private final ProductVariantRepository variants;
    private final ProductImageRepository images;
    private final CategoryService categories;
    private final ProductAdminService productAdmin;
    private final ObjectStorage storage;

    public CatalogQueryService(CatalogSearchRepository search, ProductRepository products,
                               ProductVariantRepository variants, ProductImageRepository images,
                               CategoryService categories, ProductAdminService productAdmin, ObjectStorage storage) {
        this.search = search;
        this.products = products;
        this.variants = variants;
        this.images = images;
        this.categories = categories;
        this.productAdmin = productAdmin;
        this.storage = storage;
    }

    public record SearchParams(String q, String categorySlug, BigDecimal minPrice, BigDecimal maxPrice,
                               boolean inStock, String vegMark, ProductSort sort, int page, int size) {
    }

    public record ProductCard(UUID id, String slug, String name, String shortDescription, String vegMark,
                              BigDecimal priceFrom, BigDecimal mrpFrom, boolean inStock, BigDecimal avgRating,
                              int reviewCount, String imageUrl, int variantCount) {
    }

    public record PublicVariant(UUID id, String sku, String name, BigDecimal netQuantityValue, String netQuantityUnit,
                                BigDecimal mrp, BigDecimal price, boolean inStock, boolean lowStock) {
    }

    public record ProductPage(UUID id, String slug, String name, String shortDescription, String description,
                              String hsnCode, FoodInfo food, Map<String, String> attributes, String seoTitle,
                              String seoDescription, BigDecimal avgRating, int reviewCount, Instant updatedAt,
                              List<CategoryView> breadcrumb, List<PublicVariant> variants, List<ImageView> images) {
    }

    @Transactional(readOnly = true)
    public PageResponse<ProductCard> search(SearchParams p) {
        Set<UUID> categoryIds = null;
        if (p.categorySlug() != null && !p.categorySlug().isBlank()) {
            categoryIds = categories.activeSubtreeIds(p.categorySlug().strip());
            if (categoryIds.isEmpty()) {
                return PageResponse.of(List.of(), p.page(), p.size(), 0);
            }
        }
        var result = search.search(new CatalogSearchRepository.Criteria(p.q(), categoryIds, p.minPrice(),
                p.maxPrice(), p.inStock(), p.vegMark(), CatalogSearchRepository.Sort.valueOf(p.sort().name()),
                p.page(), p.size()));
        List<ProductCard> cards = result.rows().stream().map(r -> new ProductCard(r.id(), r.slug(), r.name(),
                r.shortDescription(), r.vegMark(), r.priceFrom(), r.mrpFrom(), r.inStock(), r.avgRating(),
                r.reviewCount(), storage.publicUrl(r.imageKey()), r.variantCount())).toList();
        return PageResponse.of(cards, p.page(), p.size(), result.total());
    }

    @Transactional(readOnly = true)
    public ProductPage bySlug(String slug) {
        Product p = products.findBySlugAndStatus(slug, Product.Status.ACTIVE).orElseThrow(ApiException::notFound);
        List<ProductVariant> active = variants.findByProductIdOrderBySortOrderAscCreatedAtAsc(p.getId()).stream()
                .filter(v -> v.getStatus() == ProductVariant.Status.ACTIVE).toList();
        Map<UUID, Integer> stock = search.availability(active.stream().map(ProductVariant::getId).toList());
        List<PublicVariant> publicVariants = active.stream().map(v -> {
            int qty = stock.getOrDefault(v.getId(), 0);
            return new PublicVariant(v.getId(), v.getSku(), v.getName(), v.getNetQuantityValue(),
                    v.getNetQuantityUnit().name(), v.getMrp(), v.getPrice(), qty > 0,
                    qty > 0 && qty <= v.getLowStockThreshold());
        }).toList();
        List<ImageView> imgs = images.findByProductIdOrderBySortOrderAscCreatedAtAsc(p.getId()).stream()
                .map(productAdmin::imageView).toList();
        return new ProductPage(p.getId(), p.getSlug(), p.getName(), p.getShortDescription(), p.getDescription(),
                p.getHsnCode(), ProductAdminService.foodInfo(p), p.getAttributes(), p.getSeoTitle(),
                p.getSeoDescription(), p.getAvgRating(), p.getReviewCount(), p.getUpdatedAt(),
                categories.breadcrumb(p.getCategoryId()), publicVariants, imgs);
    }
}
