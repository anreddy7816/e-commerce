package com.foodstore.promotion.domain;

import com.foodstore.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "coupons")
public class Coupon extends BaseEntity {

    public enum Type { PERCENT, FLAT, FREE_SHIPPING }

    public enum Status { ACTIVE, DISABLED }

    @Column(nullable = false, columnDefinition = "citext")
    private String code;

    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Type type;

    @Column(nullable = false)
    private BigDecimal value;

    @Column(name = "max_discount")
    private BigDecimal maxDiscount;

    @Column(name = "min_order_value", nullable = false)
    private BigDecimal minOrderValue;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at")
    private Instant endsAt;

    @Column(name = "usage_limit_total")
    private Integer usageLimitTotal;

    @Column(name = "usage_limit_per_user", nullable = false)
    private int usageLimitPerUser = 1;

    /**
     * Maintained only by atomic SQL updates from order placement/cancellation, never written by JPA, so an
     * admin edit of the coupon can't overwrite a concurrent checkout's increment.
     */
    @Column(name = "used_count", nullable = false, updatable = false)
    private int usedCount;

    @Column(name = "first_order_only", nullable = false)
    private boolean firstOrderOnly;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "applicable_category_ids", columnDefinition = "uuid[]", nullable = false)
    private List<UUID> applicableCategoryIds = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.ACTIVE;

    protected Coupon() {
    }

    public Coupon(String code) {
        this.code = code;
    }

    public void update(String description, Type type, BigDecimal value, BigDecimal maxDiscount,
                       BigDecimal minOrderValue, Instant startsAt, Instant endsAt, Integer usageLimitTotal,
                       int usageLimitPerUser, boolean firstOrderOnly, List<UUID> applicableCategoryIds,
                       Status status) {
        this.description = description;
        this.type = type;
        this.value = value;
        this.maxDiscount = maxDiscount;
        this.minOrderValue = minOrderValue;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.usageLimitTotal = usageLimitTotal;
        this.usageLimitPerUser = usageLimitPerUser;
        this.firstOrderOnly = firstOrderOnly;
        this.applicableCategoryIds = applicableCategoryIds == null ? new ArrayList<>()
                : new ArrayList<>(applicableCategoryIds);
        this.status = status;
    }

    public boolean isLiveAt(Instant now) {
        return status == Status.ACTIVE && !now.isBefore(startsAt) && (endsAt == null || now.isBefore(endsAt));
    }

    public Map<String, Object> auditSnapshot() {
        Map<String, Object> m = new HashMap<>();
        m.put("code", code);
        m.put("type", type.name());
        m.put("value", value.toPlainString());
        m.put("status", status.name());
        m.put("startsAt", startsAt.toString());
        m.put("endsAt", endsAt == null ? null : endsAt.toString());
        m.put("usageLimitTotal", usageLimitTotal);
        return m;
    }

    public String getCode() {
        return code;
    }

    public String getDescription() {
        return description;
    }

    public Type getType() {
        return type;
    }

    public BigDecimal getValue() {
        return value;
    }

    public BigDecimal getMaxDiscount() {
        return maxDiscount;
    }

    public BigDecimal getMinOrderValue() {
        return minOrderValue;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public Instant getEndsAt() {
        return endsAt;
    }

    public Integer getUsageLimitTotal() {
        return usageLimitTotal;
    }

    public int getUsageLimitPerUser() {
        return usageLimitPerUser;
    }

    public int getUsedCount() {
        return usedCount;
    }

    public boolean isFirstOrderOnly() {
        return firstOrderOnly;
    }

    public List<UUID> getApplicableCategoryIds() {
        return List.copyOf(applicableCategoryIds);
    }

    public Status getStatus() {
        return status;
    }
}
