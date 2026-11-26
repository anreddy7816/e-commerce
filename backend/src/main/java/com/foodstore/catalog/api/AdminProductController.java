package com.foodstore.catalog.api;

import com.foodstore.catalog.application.CatalogViews.ImageView;
import com.foodstore.catalog.application.CatalogViews.ProductAdminSummary;
import com.foodstore.catalog.application.CatalogViews.ProductAdminView;
import com.foodstore.catalog.application.CatalogViews.VariantView;
import com.foodstore.catalog.application.ProductAdminService;
import com.foodstore.catalog.application.ProductAdminService.ProductInput;
import com.foodstore.catalog.application.ProductAdminService.VariantInput;
import com.foodstore.catalog.application.ProductImageService;
import com.foodstore.catalog.domain.NutritionInfo;
import com.foodstore.catalog.domain.Product;
import com.foodstore.catalog.domain.ProductVariant;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasAuthority('PERM_CATALOG')")
@Tag(name = "Admin catalog")
public class AdminProductController {

    private final ProductAdminService productAdmin;
    private final ProductImageService imageService;

    public AdminProductController(ProductAdminService productAdmin, ProductImageService imageService) {
        this.productAdmin = productAdmin;
        this.imageService = imageService;
    }

    // ------------------------------------------------------------------ DTOs

    public record ProductRequest(
            @NotNull UUID categoryId,
            @NotBlank @Size(max = 150) String name,
            @Size(max = 170) String slug,
            @Size(max = 300) String shortDescription,
            @Size(max = 20000) String description,
            boolean featured,
            @Pattern(regexp = "^[0-9]{4,8}$", message = "must be 4–8 digits") String hsnCode,
            @DecimalMin("0.00") @DecimalMax("50.00") BigDecimal gstRate,
            @Size(max = 5000) String ingredients,
            @Size(max = 20) List<@Size(max = 60) String> allergens,
            @Valid NutritionInfo nutrition,
            @Size(max = 1000) String storageInstructions,
            @Positive Integer shelfLifeDays,
            Product.VegMark vegMark,
            @Size(max = 150) String manufacturerName,
            @Size(max = 500) String manufacturerAddress,
            @Size(max = 150) String packerName,
            @Size(max = 500) String packerAddress,
            @Pattern(regexp = "^[0-9]{14}$", message = "must be the 14-digit FSSAI licence number")
            String fssaiLicenseNo,
            @Size(max = 60) String countryOfOrigin,
            @Size(max = 30) Map<@Size(max = 40) String, @Size(max = 200) String> attributes,
            @Size(max = 70) String seoTitle,
            @Size(max = 170) String seoDescription) {

        ProductInput toInput() {
            return new ProductInput(categoryId, name, slug, shortDescription, description, featured, hsnCode,
                    gstRate, ingredients, allergens, nutrition, storageInstructions, shelfLifeDays, vegMark,
                    manufacturerName, manufacturerAddress, packerName, packerAddress, fssaiLicenseNo,
                    countryOfOrigin, attributes, seoTitle, seoDescription);
        }
    }

    public record CreateProductRequest(@Valid @NotNull ProductRequest product,
                                       @Size(max = 20) List<@Valid VariantRequest> variants) {
    }

    public record UpdateProductRequest(@NotNull Long version, @Valid @NotNull ProductRequest product) {
    }

    public record StatusRequest(@NotNull Product.Status status) {
    }

    public record VariantRequest(
            @NotBlank @Size(max = 40) String sku,
            @NotBlank @Size(max = 60) String name,
            @NotNull @Positive @jakarta.validation.constraints.Digits(integer = 7, fraction = 3) BigDecimal netQuantityValue,
            @NotNull ProductVariant.Unit unit,
            @NotNull @Positive BigDecimal mrp,
            @NotNull @Positive BigDecimal price,
            @Min(1) @Max(100000) int weightGrams,
            @Positive BigDecimal lengthCm,
            @Positive BigDecimal widthCm,
            @Positive BigDecimal heightCm,
            @Min(0) @Max(10000) Integer lowStockThreshold,
            ProductVariant.Status status,
            int sortOrder) {

        VariantInput toInput() {
            return new VariantInput(sku, name, netQuantityValue, unit, mrp, price, weightGrams, lengthCm, widthCm,
                    heightCm, lowStockThreshold, status, sortOrder);
        }
    }

    public record UpdateVariantRequest(@NotNull Long version, @Valid @NotNull VariantRequest variant) {
    }

    public record ImageOrderRequest(@NotEmpty List<UUID> imageIds) {
    }

    public record ImageUpdateRequest(@Size(max = 200) String altText, UUID variantId) {
    }


    // ------------------------------------------------------------------ products

    @GetMapping("/products")
    @Operation(summary = "Search products (name or SKU), any status")
    public PageResponse<ProductAdminSummary> list(@RequestParam(required = false) String q,
                                                  @RequestParam(required = false) Product.Status status,
                                                  @RequestParam(required = false) UUID categoryId,
                                                  @RequestParam(required = false) Integer page,
                                                  @RequestParam(required = false) Integer size) {
        return productAdmin.list(q, status, categoryId, PageResponse.clampPage(page), PageResponse.clampSize(size));
    }

    @GetMapping("/products/{id}")
    @Operation(summary = "Full product incl. variants, stock, images and what blocks publishing")
    public ProductAdminView get(@PathVariable UUID id) {
        return productAdmin.get(id);
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a product (as DRAFT), optionally with variants")
    public ProductAdminView create(@Valid @RequestBody CreateProductRequest body) {
        List<VariantInput> variants = body.variants() == null ? List.of()
                : body.variants().stream().map(VariantRequest::toInput).toList();
        return productAdmin.create(body.product().toInput(), variants);
    }

    @PutMapping("/products/{id}")
    @Operation(summary = "Update product details; send the version you loaded")
    public ProductAdminView update(@PathVariable UUID id, @Valid @RequestBody UpdateProductRequest body) {
        return productAdmin.update(id, body.version(), body.product().toInput());
    }

    @PostMapping("/products/{id}/status")
    @Operation(summary = "Publish (ACTIVE), unpublish (DRAFT) or archive (ARCHIVED)")
    public ProductAdminView changeStatus(@PathVariable UUID id, @Valid @RequestBody StatusRequest body) {
        return productAdmin.changeStatus(id, body.status());
    }

    // ------------------------------------------------------------------ variants

    @PostMapping("/products/{id}/variants")
    @ResponseStatus(HttpStatus.CREATED)
    public VariantView addVariant(@PathVariable UUID id, @Valid @RequestBody VariantRequest body) {
        return productAdmin.addVariant(id, body.toInput());
    }

    @PutMapping("/variants/{variantId}")
    @Operation(summary = "Update a variant (price, SKU, status…); variants are never deleted, set INACTIVE")
    public VariantView updateVariant(@PathVariable UUID variantId, @Valid @RequestBody UpdateVariantRequest body) {
        return productAdmin.updateVariant(variantId, body.version(), body.variant().toInput());
    }

    // ------------------------------------------------------------------ images

    @PostMapping(value = "/products/{id}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Upload a JPEG/PNG/WebP photo (max 5 MB, min 200 px)")
    public ImageView uploadImage(@PathVariable UUID id, @RequestPart("file") MultipartFile file,
                                 @RequestParam(required = false) String altText,
                                 @RequestParam(required = false) UUID variantId) {
        if (altText != null && altText.length() > 200) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Alt text can be at most 200 characters");
        }
        try {
            return imageService.upload(id, file.getBytes(), altText, variantId);
        } catch (IOException e) {
            throw new ApiException(ErrorCode.UNSUPPORTED_IMAGE, "The upload could not be read");
        }
    }

    @PutMapping("/products/{id}/images/order")
    public List<ImageView> reorderImages(@PathVariable UUID id, @Valid @RequestBody ImageOrderRequest body) {
        return imageService.reorder(id, body.imageIds());
    }

    @PatchMapping("/images/{imageId}")
    public ImageView updateImage(@PathVariable UUID imageId, @Valid @RequestBody ImageUpdateRequest body) {
        return imageService.update(imageId, body.altText(), body.variantId());
    }

    @DeleteMapping("/images/{imageId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteImage(@PathVariable UUID imageId) {
        imageService.delete(imageId);
    }
}
