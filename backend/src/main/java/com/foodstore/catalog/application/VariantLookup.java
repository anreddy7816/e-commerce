package com.foodstore.catalog.application;

import com.foodstore.catalog.domain.Product;
import com.foodstore.catalog.domain.ProductVariant;
import com.foodstore.catalog.infra.ProductRepository;
import com.foodstore.catalog.infra.ProductVariantRepository;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Variant facts other modules need (inventory now; cart, checkout and orders later). */
@Service
public class VariantLookup {

    public record VariantInfo(UUID variantId, UUID productId, String sku, String productName, String variantName,
                              boolean variantActive, String productStatus, BigDecimal mrp, BigDecimal price,
                              BigDecimal gstRate, String hsnCode, int weightGrams, int lowStockThreshold) {
    }

    private final ProductVariantRepository variants;
    private final ProductRepository products;

    public VariantLookup(ProductVariantRepository variants, ProductRepository products) {
        this.variants = variants;
        this.products = products;
    }

    @Transactional(readOnly = true)
    public Optional<VariantInfo> find(UUID variantId) {
        return Optional.ofNullable(findAll(java.util.List.of(variantId)).get(variantId));
    }

    @Transactional(readOnly = true)
    public Map<UUID, VariantInfo> findAll(Collection<UUID> variantIds) {
        Map<UUID, VariantInfo> result = new HashMap<>();
        var found = variants.findAllById(variantIds);
        Map<UUID, Product> byId = products.findAllById(found.stream().map(ProductVariant::getProductId).distinct()
                .toList()).stream().collect(Collectors.toMap(Product::getId, Function.identity()));
        for (ProductVariant v : found) {
            Product p = byId.get(v.getProductId());
            result.put(v.getId(), new VariantInfo(v.getId(), p.getId(), v.getSku(), p.getName(), v.getName(),
                    v.getStatus() == ProductVariant.Status.ACTIVE, p.getStatus().name(), v.getMrp(), v.getPrice(),
                    p.getGstRate(), p.getHsnCode(), v.getWeightGrams(), v.getLowStockThreshold()));
        }
        return result;
    }
}
