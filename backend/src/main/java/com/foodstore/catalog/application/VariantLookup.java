package com.foodstore.catalog.application;

import com.foodstore.catalog.domain.Category;
import com.foodstore.catalog.domain.Product;
import com.foodstore.catalog.domain.ProductImage;
import com.foodstore.catalog.domain.ProductVariant;
import com.foodstore.catalog.infra.CatalogSearchRepository;
import com.foodstore.catalog.infra.CategoryRepository;
import com.foodstore.catalog.infra.ProductImageRepository;
import com.foodstore.catalog.infra.ProductRepository;
import com.foodstore.catalog.infra.ProductVariantRepository;
import com.foodstore.common.storage.ObjectStorage;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Variant facts other modules need (inventory, cart, pricing, and orders later). */
@Service
public class VariantLookup {

    /**
     * @param categoryPath  the product's category followed by its ancestors (for category-limited coupons)
     * @param available     sellable units right now (see {@code sellable_stock})
     * @param purchasable   variant ACTIVE and product published
     */
    public record VariantInfo(UUID variantId, UUID productId, String sku, String productName, String productSlug,
                              String variantName, boolean variantActive, String productStatus, BigDecimal mrp,
                              BigDecimal price, BigDecimal gstRate, String hsnCode, int weightGrams,
                              int lowStockThreshold, List<UUID> categoryPath, String thumbUrl, int available) {

        public boolean purchasable() {
            return variantActive && "ACTIVE".equals(productStatus);
        }
    }

    private final ProductVariantRepository variants;
    private final ProductRepository products;
    private final CategoryRepository categories;
    private final ProductImageRepository images;
    private final CatalogSearchRepository search;
    private final ObjectStorage storage;

    public VariantLookup(ProductVariantRepository variants, ProductRepository products, CategoryRepository categories,
                         ProductImageRepository images, CatalogSearchRepository search, ObjectStorage storage) {
        this.variants = variants;
        this.products = products;
        this.categories = categories;
        this.images = images;
        this.search = search;
        this.storage = storage;
    }

    @Transactional(readOnly = true)
    public Optional<VariantInfo> find(UUID variantId) {
        return Optional.ofNullable(findAll(List.of(variantId)).get(variantId));
    }

    @Transactional(readOnly = true)
    public Map<UUID, VariantInfo> findAll(Collection<UUID> variantIds) {
        Map<UUID, VariantInfo> result = new HashMap<>();
        if (variantIds.isEmpty()) {
            return result;
        }
        List<ProductVariant> found = variants.findAllById(variantIds);
        List<UUID> productIds = found.stream().map(ProductVariant::getProductId).distinct().toList();
        Map<UUID, Product> byId = products.findAllById(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        Map<UUID, String> thumbs = new HashMap<>();
        for (ProductImage img : images.findByProductIdInOrderBySortOrderAscCreatedAtAsc(productIds)) {
            thumbs.putIfAbsent(img.getProductId(), storage.publicUrl(img.getThumbKey()));
        }
        Map<UUID, Category> allCategories = categories.findAll().stream()
                .collect(Collectors.toMap(Category::getId, Function.identity()));
        Map<UUID, Integer> stock = search.availability(found.stream().map(ProductVariant::getId).toList());

        for (ProductVariant v : found) {
            Product p = byId.get(v.getProductId());
            result.put(v.getId(), new VariantInfo(v.getId(), p.getId(), v.getSku(), p.getName(), p.getSlug(),
                    v.getName(), v.getStatus() == ProductVariant.Status.ACTIVE, p.getStatus().name(), v.getMrp(),
                    v.getPrice(), p.getGstRate(), p.getHsnCode(), v.getWeightGrams(), v.getLowStockThreshold(),
                    path(p.getCategoryId(), allCategories), thumbs.get(p.getId()),
                    stock.getOrDefault(v.getId(), 0)));
        }
        return result;
    }

    /** Published products by id, for wishlists: id → (name, slug, thumb, priceFrom, inStock). */
    public record ProductCardInfo(UUID productId, String name, String slug, String thumbUrl, BigDecimal priceFrom,
                                  BigDecimal mrpFrom, boolean inStock, boolean published) {
    }

    @Transactional(readOnly = true)
    public Map<UUID, ProductCardInfo> productCards(Collection<UUID> productIds) {
        Map<UUID, ProductCardInfo> result = new HashMap<>();
        if (productIds.isEmpty()) {
            return result;
        }
        List<Product> ps = products.findAllById(productIds);
        Map<UUID, List<ProductVariant>> vs = variants.findByProductIdInOrderBySortOrderAscCreatedAtAsc(productIds)
                .stream().filter(v -> v.getStatus() == ProductVariant.Status.ACTIVE)
                .collect(Collectors.groupingBy(ProductVariant::getProductId));
        Map<UUID, Integer> stock = search.availability(vs.values().stream().flatMap(List::stream)
                .map(ProductVariant::getId).toList());
        Map<UUID, String> thumbs = new HashMap<>();
        for (ProductImage img : images.findByProductIdInOrderBySortOrderAscCreatedAtAsc(productIds)) {
            thumbs.putIfAbsent(img.getProductId(), storage.publicUrl(img.getThumbKey()));
        }
        for (Product p : ps) {
            List<ProductVariant> active = vs.getOrDefault(p.getId(), List.of());
            ProductVariant cheapest = active.stream().min((a, b) -> a.getPrice().compareTo(b.getPrice())).orElse(null);
            boolean inStock = active.stream().anyMatch(v -> stock.getOrDefault(v.getId(), 0) > 0);
            result.put(p.getId(), new ProductCardInfo(p.getId(), p.getName(), p.getSlug(), thumbs.get(p.getId()),
                    cheapest == null ? null : cheapest.getPrice(), cheapest == null ? null : cheapest.getMrp(),
                    inStock, p.getStatus() == Product.Status.ACTIVE && !active.isEmpty()));
        }
        return result;
    }

    private static List<UUID> path(UUID categoryId, Map<UUID, Category> all) {
        List<UUID> path = new ArrayList<>();
        UUID current = categoryId;
        while (current != null && path.size() < 10) {
            path.add(current);
            Category c = all.get(current);
            current = c == null ? null : c.getParentId();
        }
        return path;
    }
}
