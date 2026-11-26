package com.foodstore.catalog.api;

import com.foodstore.catalog.application.CatalogQueryService;
import com.foodstore.catalog.application.CatalogQueryService.ProductCard;
import com.foodstore.catalog.application.CatalogQueryService.ProductPage;
import com.foodstore.catalog.application.CategoryService;
import com.foodstore.catalog.application.CategoryService.CategoryNode;
import com.foodstore.catalog.application.CatalogQueryService.ProductSort;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Catalog", description = "Public categories, product listing/search and product pages")
public class CatalogController {

    private static final CacheControl SHORT_CACHE = CacheControl.maxAge(java.time.Duration.ofSeconds(60)).cachePublic();

    private final CategoryService categories;
    private final CatalogQueryService catalog;

    public CatalogController(CategoryService categories, CatalogQueryService catalog) {
        this.categories = categories;
        this.catalog = catalog;
    }

    @GetMapping("/categories")
    @Operation(summary = "Active category tree")
    public ResponseEntity<List<CategoryNode>> categories() {
        return ResponseEntity.ok().cacheControl(SHORT_CACHE).body(categories.publicTree());
    }

    @GetMapping("/products")
    @Operation(summary = "List / search products",
            description = "Sort: relevance (default), price_asc, price_desc, newest, rating. In-stock products first.")
    public ResponseEntity<PageResponse<ProductCard>> products(
            @RequestParam(required = false) @Parameter(description = "Search text") String q,
            @RequestParam(required = false) @Parameter(description = "Category slug (includes sub-categories)")
            String category,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            @RequestParam(defaultValue = "false") boolean inStock,
            @RequestParam(required = false) @Parameter(description = "VEG or NON_VEG") String veg,
            @RequestParam(defaultValue = "relevance") String sort,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        if (q != null && q.length() > 100) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Search text is too long");
        }
        String vegMark = null;
        if (veg != null && !veg.isBlank()) {
            vegMark = veg.strip().toUpperCase(Locale.ROOT);
            if (!vegMark.equals("VEG") && !vegMark.equals("NON_VEG")) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "veg must be VEG or NON_VEG");
            }
        }
        ProductSort sortOrder;
        try {
            sortOrder = ProductSort.valueOf(sort.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                    "sort must be one of relevance, price_asc, price_desc, newest, rating");
        }
        var result = catalog.search(new CatalogQueryService.SearchParams(q, category, minPrice, maxPrice, inStock,
                vegMark, sortOrder, PageResponse.clampPage(page), PageResponse.clampSize(size)));
        return ResponseEntity.ok().cacheControl(SHORT_CACHE).body(result);
    }

    @GetMapping("/products/{slug}")
    @Operation(summary = "Product page by slug (only published products)")
    public ResponseEntity<ProductPage> product(@PathVariable String slug) {
        return ResponseEntity.ok().cacheControl(SHORT_CACHE).body(catalog.bySlug(slug));
    }
}
