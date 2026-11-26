package com.foodstore.catalog.api;

import com.foodstore.catalog.application.CategoryService;
import com.foodstore.catalog.application.CategoryService.CategoryData;
import com.foodstore.catalog.application.CategoryService.CategoryView;
import com.foodstore.catalog.domain.Category;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/categories")
@PreAuthorize("hasAuthority('PERM_CATALOG')")
@Tag(name = "Admin catalog")
public class AdminCategoryController {

    private final CategoryService categories;

    public AdminCategoryController(CategoryService categories) {
        this.categories = categories;
    }

    public record CategoryRequest(
            UUID parentId,
            @NotBlank @Size(max = 80) String name,
            @Size(max = 100) String slug,
            @Size(max = 2000) String description,
            int sortOrder,
            Category.Status status,
            @Size(max = 70) String seoTitle,
            @Size(max = 170) String seoDescription) {

        CategoryData toData() {
            return new CategoryData(parentId, name, slug, description, sortOrder, status, seoTitle, seoDescription);
        }
    }

    public record CategoryUpdateRequest(@NotNull Long version, @Valid @NotNull CategoryRequest category) {
    }

    @GetMapping
    @Operation(summary = "All categories (flat, including hidden)")
    public List<CategoryView> list() {
        return categories.listAll();
    }

    @GetMapping("/{id}")
    public CategoryView get(@PathVariable UUID id) {
        return categories.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CategoryView create(@Valid @RequestBody CategoryRequest body) {
        return categories.create(body.toData());
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update; send the version you loaded (409 if someone else changed it)")
    public CategoryView update(@PathVariable UUID id, @Valid @RequestBody CategoryUpdateRequest body) {
        return categories.update(id, body.version(), body.category().toData());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete an empty category (409 CATEGORY_IN_USE otherwise)")
    public void delete(@PathVariable UUID id) {
        categories.delete(id);
    }
}
