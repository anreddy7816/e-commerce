package com.foodstore.catalog.application;

import com.foodstore.catalog.application.CatalogViews.ImageView;
import com.foodstore.catalog.domain.ProductImage;
import com.foodstore.catalog.domain.ProductVariant;
import com.foodstore.catalog.infra.ImageProcessor;
import com.foodstore.catalog.infra.ProductImageRepository;
import com.foodstore.catalog.infra.ProductRepository;
import com.foodstore.catalog.infra.ProductVariantRepository;
import com.foodstore.common.audit.AuditService;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.persistence.Uuids;
import com.foodstore.common.storage.ObjectStorage;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.foodstore.catalog.application.CategoryService.trim;

/** Product photo upload, ordering, alt text and removal. */
@Service
public class ProductImageService {

    static final int MAX_IMAGES_PER_PRODUCT = 12;

    private final ProductRepository products;
    private final ProductVariantRepository variants;
    private final ProductImageRepository images;
    private final ImageProcessor processor;
    private final ObjectStorage storage;
    private final ProductAdminService productAdmin;
    private final AuditService audit;

    public ProductImageService(ProductRepository products, ProductVariantRepository variants,
                               ProductImageRepository images, ImageProcessor processor, ObjectStorage storage,
                               ProductAdminService productAdmin, AuditService audit) {
        this.products = products;
        this.variants = variants;
        this.images = images;
        this.processor = processor;
        this.storage = storage;
        this.productAdmin = productAdmin;
        this.audit = audit;
    }

    @Transactional
    public ImageView upload(UUID productId, byte[] content, String altText, UUID variantId) {
        products.findById(productId).orElseThrow(ApiException::notFound);
        validateVariant(productId, variantId);
        long count = images.countByProductId(productId);
        if (count >= MAX_IMAGES_PER_PRODUCT) {
            throw new ApiException(ErrorCode.LIMIT_EXCEEDED, "A product can have at most " + MAX_IMAGES_PER_PRODUCT
                    + " images");
        }
        ImageProcessor.Processed processed = processor.process(content);
        String base = "products/" + productId + "/" + Uuids.v7();
        String mainKey = base + "." + processed.extension();
        String thumbKey = base + "_thumb." + processed.extension();
        storage.put(mainKey, processed.main(), processed.contentType());
        storage.put(thumbKey, processed.thumb(), processed.contentType());

        ProductImage image = new ProductImage(productId, variantId, mainKey, thumbKey, trim(altText),
                processed.width(), processed.height(), (int) count);
        images.save(image);
        audit.record("PRODUCT_IMAGE_ADDED", "PRODUCT", productId, null, Map.of("imageId", image.getId().toString()));
        return productAdmin.imageView(image);
    }

    /** {@code orderedIds} must contain exactly the product's image ids, in the new order. */
    @Transactional
    public List<ImageView> reorder(UUID productId, List<UUID> orderedIds) {
        List<ProductImage> current = images.findByProductIdOrderBySortOrderAscCreatedAtAsc(productId);
        if (orderedIds == null || orderedIds.size() != current.size()
                || !new HashSet<>(orderedIds).equals(new HashSet<>(current.stream().map(ProductImage::getId).toList()))) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Send every image id of this product exactly once");
        }
        for (ProductImage img : current) {
            img.setSortOrder(orderedIds.indexOf(img.getId()));
        }
        audit.record("PRODUCT_IMAGES_REORDERED", "PRODUCT", productId, null,
                Map.of("order", orderedIds.stream().map(UUID::toString).toList()));
        return current.stream().sorted((a, b) -> Integer.compare(a.getSortOrder(), b.getSortOrder()))
                .map(productAdmin::imageView).toList();
    }

    @Transactional
    public ImageView update(UUID imageId, String altText, UUID variantId) {
        ProductImage image = images.findById(imageId).orElseThrow(ApiException::notFound);
        validateVariant(image.getProductId(), variantId);
        image.setAltText(trim(altText));
        image.setVariantId(variantId);
        audit.record("PRODUCT_IMAGE_UPDATED", "PRODUCT", image.getProductId(), null,
                Map.of("imageId", imageId.toString()));
        return productAdmin.imageView(image);
    }

    /**
     * Removes the image from the product. Files stay in storage because order history may still show the
     * thumbnail captured at purchase time; an orphan clean-up job can remove unreferenced files later.
     */
    @Transactional
    public void delete(UUID imageId) {
        ProductImage image = images.findById(imageId).orElseThrow(ApiException::notFound);
        UUID productId = image.getProductId();
        images.delete(image);
        images.flush();
        List<ProductImage> rest = images.findByProductIdOrderBySortOrderAscCreatedAtAsc(productId);
        for (int i = 0; i < rest.size(); i++) {
            rest.get(i).setSortOrder(i);
        }
        audit.record("PRODUCT_IMAGE_REMOVED", "PRODUCT", productId, Map.of("imageId", imageId.toString()), null);
    }

    private void validateVariant(UUID productId, UUID variantId) {
        if (variantId == null) {
            return;
        }
        ProductVariant v = variants.findById(variantId).orElse(null);
        if (v == null || !v.getProductId().equals(productId)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Variant doesn't belong to this product");
        }
    }
}
