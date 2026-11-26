package com.foodstore.catalog.domain;

import com.foodstore.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Product category. Hierarchical via {@code parentId}; new categories need no code changes. */
@Entity
@Table(name = "categories")
public class Category extends BaseEntity {

    public enum Status { ACTIVE, HIDDEN }

    @Column(name = "parent_id")
    private UUID parentId;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String slug;

    private String description;

    @Column(name = "image_key")
    private String imageKey;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.ACTIVE;

    @Column(name = "seo_title")
    private String seoTitle;

    @Column(name = "seo_description")
    private String seoDescription;

    protected Category() {
    }

    public Category(String name, String slug) {
        this.name = name;
        this.slug = slug;
    }

    public void update(UUID parentId, String name, String slug, String description, int sortOrder, Status status,
                       String seoTitle, String seoDescription) {
        this.parentId = parentId;
        this.name = name;
        this.slug = slug;
        this.description = description;
        this.sortOrder = sortOrder;
        this.status = status;
        this.seoTitle = seoTitle;
        this.seoDescription = seoDescription;
    }

    public Map<String, Object> auditSnapshot() {
        Map<String, Object> m = new HashMap<>();
        m.put("name", name);
        m.put("slug", slug);
        m.put("parentId", parentId == null ? null : parentId.toString());
        m.put("status", status.name());
        m.put("sortOrder", sortOrder);
        return m;
    }

    public UUID getParentId() {
        return parentId;
    }

    public String getName() {
        return name;
    }

    public String getSlug() {
        return slug;
    }

    public String getDescription() {
        return description;
    }

    public String getImageKey() {
        return imageKey;
    }

    public void setImageKey(String imageKey) {
        this.imageKey = imageKey;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public Status getStatus() {
        return status;
    }

    public String getSeoTitle() {
        return seoTitle;
    }

    public String getSeoDescription() {
        return seoDescription;
    }
}
