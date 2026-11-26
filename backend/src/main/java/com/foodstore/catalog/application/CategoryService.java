package com.foodstore.catalog.application;

import com.foodstore.catalog.domain.Category;
import com.foodstore.catalog.infra.CategoryRepository;
import com.foodstore.catalog.infra.ProductRepository;
import com.foodstore.common.audit.AuditService;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.storage.ObjectStorage;
import com.foodstore.common.util.Slugs;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Category management (admin) and the public category tree. */
@Service
public class CategoryService {

    static final int MAX_DEPTH = 3;

    private final CategoryRepository categories;
    private final ProductRepository products;
    private final AuditService audit;
    private final ObjectStorage storage;

    public CategoryService(CategoryRepository categories, ProductRepository products, AuditService audit,
                           ObjectStorage storage) {
        this.categories = categories;
        this.products = products;
        this.audit = audit;
        this.storage = storage;
    }

    public record CategoryData(UUID parentId, String name, String slug, String description, int sortOrder,
                               Category.Status status, String seoTitle, String seoDescription) {
    }

    public record CategoryView(UUID id, UUID parentId, String name, String slug, String description, String imageUrl,
                               int sortOrder, String status, String seoTitle, String seoDescription, long version) {
    }

    public record CategoryNode(UUID id, String name, String slug, String description, String imageUrl,
                               String seoTitle, String seoDescription, List<CategoryNode> children) {
    }

    // ------------------------------------------------------------------ admin

    @Transactional(readOnly = true)
    public List<CategoryView> listAll() {
        return categories.findAllByOrderBySortOrderAscNameAsc().stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public CategoryView get(UUID id) {
        return view(find(id));
    }

    @Transactional
    public CategoryView create(CategoryData data) {
        String slug = resolveSlug(data.slug(), data.name(), null);
        Category category = new Category(data.name().strip(), slug);
        validateParent(null, data.parentId());
        category.update(data.parentId(), data.name().strip(), slug, trim(data.description()), data.sortOrder(),
                data.status() == null ? Category.Status.ACTIVE : data.status(), trim(data.seoTitle()),
                trim(data.seoDescription()));
        categories.save(category);
        audit.record("CATEGORY_CREATED", "CATEGORY", category.getId(), null, category.auditSnapshot());
        return view(category);
    }

    @Transactional
    public CategoryView update(UUID id, long expectedVersion, CategoryData data) {
        Category category = find(id);
        checkVersion(category.getVersion(), expectedVersion);
        Map<String, Object> before = category.auditSnapshot();
        validateParent(id, data.parentId());
        String slug = resolveSlug(data.slug(), data.name(), id);
        category.update(data.parentId(), data.name().strip(), slug, trim(data.description()), data.sortOrder(),
                data.status() == null ? category.getStatus() : data.status(), trim(data.seoTitle()),
                trim(data.seoDescription()));
        categories.flush();
        audit.record("CATEGORY_UPDATED", "CATEGORY", id, before, category.auditSnapshot());
        return view(category);
    }

    /** Only empty categories (no sub-categories, no products) can be deleted; otherwise hide them. */
    @Transactional
    public void delete(UUID id) {
        Category category = find(id);
        if (categories.existsByParentId(id) || products.existsByCategoryId(id)) {
            throw new ApiException(ErrorCode.CATEGORY_IN_USE,
                    "This category has sub-categories or products. Move them first, or hide the category.");
        }
        audit.record("CATEGORY_DELETED", "CATEGORY", id, category.auditSnapshot(), null);
        categories.delete(category);
    }

    // ------------------------------------------------------------------ public

    /** Active categories as a tree; children of hidden categories are hidden too. */
    @Transactional(readOnly = true)
    public List<CategoryNode> publicTree() {
        List<Category> all = categories.findAllByOrderBySortOrderAscNameAsc();
        Map<UUID, List<Category>> byParent = new HashMap<>();
        for (Category c : all) {
            if (c.getStatus() == Category.Status.ACTIVE) {
                byParent.computeIfAbsent(c.getParentId(), k -> new ArrayList<>()).add(c);
            }
        }
        return children(null, byParent);
    }

    /**
     * The category with this slug plus all its active descendants, for "browse category" filters.
     * Empty if the slug is unknown or hidden.
     */
    @Transactional(readOnly = true)
    public Set<UUID> activeSubtreeIds(String slug) {
        Category root = categories.findBySlug(slug).filter(c -> c.getStatus() == Category.Status.ACTIVE)
                .orElse(null);
        if (root == null) {
            return Set.of();
        }
        List<Category> all = categories.findAll();
        Set<UUID> result = new HashSet<>();
        collect(root.getId(), all, result);
        return result;
    }

    @Transactional(readOnly = true)
    public List<CategoryView> breadcrumb(UUID categoryId) {
        List<CategoryView> path = new ArrayList<>();
        UUID current = categoryId;
        int guard = 0;
        while (current != null && guard++ < 10) {
            Category c = categories.findById(current).orElse(null);
            if (c == null) {
                break;
            }
            path.add(0, view(c));
            current = c.getParentId();
        }
        return path;
    }

    // ------------------------------------------------------------------ helpers

    private List<CategoryNode> children(UUID parentId, Map<UUID, List<Category>> byParent) {
        return byParent.getOrDefault(parentId, List.of()).stream()
                .sorted(Comparator.comparingInt(Category::getSortOrder).thenComparing(Category::getName))
                .map(c -> new CategoryNode(c.getId(), c.getName(), c.getSlug(), c.getDescription(),
                        storage.publicUrl(c.getImageKey()), c.getSeoTitle(), c.getSeoDescription(),
                        children(c.getId(), byParent)))
                .toList();
    }

    private static void collect(UUID id, List<Category> all, Set<UUID> out) {
        out.add(id);
        for (Category c : all) {
            if (id.equals(c.getParentId()) && c.getStatus() == Category.Status.ACTIVE && !out.contains(c.getId())) {
                collect(c.getId(), all, out);
            }
        }
    }

    /** Parent must exist, must not be the category itself or one of its descendants, and depth ≤ 3. */
    private void validateParent(UUID selfId, UUID parentId) {
        if (parentId == null) {
            return;
        }
        int depth = 1;
        UUID current = parentId;
        while (current != null) {
            if (current.equals(selfId)) {
                throw new ApiException(ErrorCode.INVALID_CATEGORY_PARENT,
                        "A category can't be placed inside itself or its own sub-category");
            }
            Category c = categories.findById(current).orElseThrow(() -> new ApiException(
                    ErrorCode.INVALID_CATEGORY_PARENT, "Parent category not found"));
            depth++;
            current = c.getParentId();
        }
        if (depth > MAX_DEPTH) {
            throw new ApiException(ErrorCode.INVALID_CATEGORY_PARENT,
                    "Categories can be nested at most " + MAX_DEPTH + " levels deep");
        }
    }

    private String resolveSlug(String requested, String name, UUID selfId) {
        if (requested == null || requested.isBlank()) {
            return Slugs.unique(Slugs.from(name), s -> selfId == null
                    ? categories.existsBySlug(s) : categories.existsBySlugAndIdNot(s, selfId));
        }
        String slug = requested.strip();
        if (!Slugs.isValid(slug)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                    "Slug may contain only lowercase letters, digits and single hyphens");
        }
        boolean taken = selfId == null ? categories.existsBySlug(slug) : categories.existsBySlugAndIdNot(slug, selfId);
        if (taken) {
            throw new ApiException(ErrorCode.SLUG_ALREADY_EXISTS, "Another category already uses this slug");
        }
        return slug;
    }

    private Category find(UUID id) {
        return categories.findById(id).orElseThrow(ApiException::notFound);
    }

    private CategoryView view(Category c) {
        return new CategoryView(c.getId(), c.getParentId(), c.getName(), c.getSlug(), c.getDescription(),
                storage.publicUrl(c.getImageKey()), c.getSortOrder(), c.getStatus().name(), c.getSeoTitle(),
                c.getSeoDescription(), c.getVersion() == null ? 0 : c.getVersion());
    }

    static void checkVersion(Long actual, long expected) {
        if (!Objects.equals(actual == null ? 0L : actual, expected)) {
            throw new ApiException(ErrorCode.CONCURRENT_MODIFICATION,
                    "Someone else changed this item since you opened it. Reload and try again.");
        }
    }

    static String trim(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
