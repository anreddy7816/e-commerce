package com.foodstore.promotion.application;

import com.foodstore.common.audit.AuditService;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.money.Money;
import com.foodstore.common.web.PageResponse;
import com.foodstore.promotion.domain.Coupon;
import com.foodstore.promotion.domain.CouponRedemption;
import org.springframework.transaction.annotation.Propagation;
import com.foodstore.promotion.infra.CouponRedemptionRepository;
import com.foodstore.promotion.infra.CouponRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Coupon administration and eligibility checks. Discount amounts are computed by the price calculator. */
@Service
public class CouponService {

    private static final Pattern CODE = Pattern.compile("^[A-Z0-9_-]{3,30}$");

    private final CouponRepository coupons;
    private final CouponRedemptionRepository redemptions;
    private final ObjectProvider<OrderHistoryPort> orderHistory;
    private final AuditService audit;
    private final Clock clock;

    public CouponService(CouponRepository coupons, CouponRedemptionRepository redemptions,
                         ObjectProvider<OrderHistoryPort> orderHistory, AuditService audit, Clock clock) {
        this.coupons = coupons;
        this.redemptions = redemptions;
        this.orderHistory = orderHistory;
        this.audit = audit;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ eligibility

    /** Why a coupon was not applied (stable values the storefront can translate). */
    public enum Rejection {
        NOT_FOUND, NOT_ACTIVE, MIN_ORDER_NOT_MET, NO_ELIGIBLE_ITEMS, USAGE_LIMIT_REACHED, ALREADY_USED,
        FIRST_ORDER_ONLY, SIGN_IN_REQUIRED
    }

    /** A cart line as the coupon sees it. {@code categoryPath} = product category and its ancestors. */
    public record CouponLine(UUID variantId, List<UUID> categoryPath) {
    }

    public record CouponContext(String code, BigDecimal itemsSubtotal, List<CouponLine> lines, UUID userId,
                                String phone) {
    }

    /**
     * Result of the eligibility check. When {@code applied}, {@code eligibleVariantIds} are the lines the
     * discount may be spread over and {@code type/value/maxDiscount} describe the discount rule.
     */
    public record CouponCheck(String code, boolean applied, Rejection rejection, String message, UUID couponId,
                              DiscountType type, BigDecimal value, BigDecimal maxDiscount,
                              Set<UUID> eligibleVariantIds) {

        static CouponCheck rejected(String code, Rejection r, String message) {
            return new CouponCheck(code, false, r, message, null, null, null, null, Set.of());
        }
    }

    @Transactional(readOnly = true)
    public CouponCheck check(CouponContext ctx) {
        String code = normalize(ctx.code());
        Coupon coupon = coupons.findByCode(code).orElse(null);
        if (coupon == null) {
            return CouponCheck.rejected(code, Rejection.NOT_FOUND, "This coupon code isn't valid");
        }
        Instant now = clock.instant();
        if (!coupon.isLiveAt(now)) {
            return CouponCheck.rejected(code, Rejection.NOT_ACTIVE, "This coupon has expired or isn't active yet");
        }
        if (ctx.itemsSubtotal().compareTo(coupon.getMinOrderValue()) < 0) {
            BigDecimal more = Money.round(coupon.getMinOrderValue().subtract(ctx.itemsSubtotal()));
            return CouponCheck.rejected(code, Rejection.MIN_ORDER_NOT_MET,
                    "Add items worth ₹" + more.toPlainString() + " more to use this coupon");
        }
        Set<UUID> eligible = ctx.lines().stream()
                .filter(l -> coupon.getApplicableCategoryIds().isEmpty()
                        || l.categoryPath().stream().anyMatch(coupon.getApplicableCategoryIds()::contains))
                .map(CouponLine::variantId)
                .collect(Collectors.toSet());
        if (eligible.isEmpty()) {
            return CouponCheck.rejected(code, Rejection.NO_ELIGIBLE_ITEMS,
                    "This coupon doesn't apply to the items in your cart");
        }
        if (coupon.getUsageLimitTotal() != null && coupon.getUsedCount() >= coupon.getUsageLimitTotal()) {
            return CouponCheck.rejected(code, Rejection.USAGE_LIMIT_REACHED, "This coupon has been fully redeemed");
        }
        boolean identified = ctx.userId() != null || ctx.phone() != null;
        if (coupon.isFirstOrderOnly()) {
            if (!identified) {
                return CouponCheck.rejected(code, Rejection.SIGN_IN_REQUIRED,
                        "Sign in or enter your phone number to use this first-order coupon");
            }
            OrderHistoryPort history = orderHistory.getIfAvailable();
            long orders = history == null ? 0 : history.countPlacedOrders(ctx.userId(), ctx.phone());
            if (orders > 0) {
                return CouponCheck.rejected(code, Rejection.FIRST_ORDER_ONLY, "This coupon is for first orders only");
            }
        }
        if (identified && redemptions.countActiveUses(coupon.getId(), ctx.userId(), ctx.phone())
                >= coupon.getUsageLimitPerUser()) {
            return CouponCheck.rejected(code, Rejection.ALREADY_USED, "You've already used this coupon");
        }
        return new CouponCheck(code, true, null, coupon.getDescription(), coupon.getId(),
                DiscountType.valueOf(coupon.getType().name()),
                coupon.getValue(), coupon.getMaxDiscount(), eligible);
    }

    // ------------------------------------------------------------------ redemption (called by order placement)

    /**
     * Takes one use of an already-checked coupon for an order, atomically: the usage counter is incremented
     * with a conditional UPDATE that row-locks the coupon, then the per-customer limit is re-counted under
     * that lock. Throws {@code COUPON_INVALID} (and the caller's transaction rolls back) if a limit was reached
     * by a concurrent order in the meantime.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reserve(UUID couponId, UUID orderId, UUID userId, String phone, BigDecimal discount) {
        Coupon coupon = coupons.findById(couponId).orElseThrow(ApiException::notFound);
        if (coupons.takeUse(couponId) == 0) {
            throw new ApiException(ErrorCode.COUPON_INVALID, "This coupon has just been fully redeemed",
                    Map.of("rejection", Rejection.USAGE_LIMIT_REACHED.name()));
        }
        if ((userId != null || phone != null)
                && redemptions.countActiveUses(couponId, userId, phone) >= coupon.getUsageLimitPerUser()) {
            throw new ApiException(ErrorCode.COUPON_INVALID, "You've already used this coupon",
                    Map.of("rejection", Rejection.ALREADY_USED.name()));
        }
        redemptions.save(new CouponRedemption(couponId, orderId, userId, phone, discount));
    }

    /** The order was paid (or is COD): the use is final. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void confirm(UUID orderId) {
        redemptions.findByOrderId(orderId).ifPresent(r -> {
            if (r.getStatus() == CouponRedemption.Status.RELEASED) {
                // late payment for an order whose coupon was already released: the customer paid the
                // discounted price, so the use counts again even if that goes over the limit
                coupons.forceTakeUse(r.getCouponId());
            }
            r.setStatus(CouponRedemption.Status.CONFIRMED);
        });
    }

    /** The order was cancelled or timed out: the use is given back. Safe to call twice. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void release(UUID orderId) {
        redemptions.findByOrderId(orderId).ifPresent(r -> {
            if (r.getStatus() != CouponRedemption.Status.RELEASED) {
                coupons.giveBackUse(r.getCouponId());
                r.setStatus(CouponRedemption.Status.RELEASED);
            }
        });
    }

    // ------------------------------------------------------------------ admin

    public record CouponInput(String code, String description, Coupon.Type type, BigDecimal value,
                              BigDecimal maxDiscount, BigDecimal minOrderValue, Instant startsAt, Instant endsAt,
                              Integer usageLimitTotal, Integer usageLimitPerUser, boolean firstOrderOnly,
                              List<UUID> applicableCategoryIds, Coupon.Status status) {
    }

    public record CouponView(UUID id, String code, String description, String type, BigDecimal value,
                             BigDecimal maxDiscount, BigDecimal minOrderValue, Instant startsAt, Instant endsAt,
                             Integer usageLimitTotal, int usageLimitPerUser, int usedCount, boolean firstOrderOnly,
                             List<UUID> applicableCategoryIds, String status, boolean live, long version) {
    }

    @Transactional(readOnly = true)
    public PageResponse<CouponView> list(String q, Coupon.Status status, int page, int size) {
        var result = coupons.search(q == null || q.isBlank() ? null : q.strip(), status,
                PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt")));
        return PageResponse.of(result, this::view);
    }

    @Transactional(readOnly = true)
    public CouponView get(UUID id) {
        return view(coupons.findById(id).orElseThrow(ApiException::notFound));
    }

    @Transactional
    public CouponView create(CouponInput in) {
        String code = normalize(in.code());
        if (!CODE.matcher(code).matches()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Code must be 3–30 letters, digits, '-' or '_'");
        }
        if (coupons.existsByCode(code)) {
            throw new ApiException(ErrorCode.COUPON_CODE_EXISTS, "Coupon " + code + " already exists");
        }
        Coupon coupon = new Coupon(code);
        apply(coupon, in, Coupon.Status.ACTIVE);
        coupons.save(coupon);
        audit.record("COUPON_CREATED", "COUPON", coupon.getId(), null, coupon.auditSnapshot());
        return view(coupon);
    }

    /** The code itself can't change (it may already be printed or shared); create a new coupon instead. */
    @Transactional
    public CouponView update(UUID id, long expectedVersion, CouponInput in) {
        Coupon coupon = coupons.findById(id).orElseThrow(ApiException::notFound);
        if (!Objects.equals(coupon.getVersion() == null ? 0L : coupon.getVersion(), expectedVersion)) {
            throw new ApiException(ErrorCode.CONCURRENT_MODIFICATION,
                    "Someone else changed this coupon. Reload and try again.");
        }
        Map<String, Object> before = coupon.auditSnapshot();
        apply(coupon, in, coupon.getStatus());
        coupons.flush();
        audit.record("COUPON_UPDATED", "COUPON", id, before, coupon.auditSnapshot());
        return view(coupon);
    }

    private void apply(Coupon c, CouponInput in, Coupon.Status defaultStatus) {
        BigDecimal value = in.value() == null ? BigDecimal.ZERO : Money.round(in.value());
        switch (in.type()) {
            case PERCENT -> {
                if (value.signum() <= 0 || value.compareTo(BigDecimal.valueOf(100)) > 0) {
                    throw new ApiException(ErrorCode.VALIDATION_FAILED, "Percentage must be between 0 and 100");
                }
            }
            case FLAT -> {
                if (value.signum() <= 0) {
                    throw new ApiException(ErrorCode.VALIDATION_FAILED, "Flat discount must be greater than 0");
                }
            }
            case FREE_SHIPPING -> value = Money.ZERO;
        }
        if (in.maxDiscount() != null && in.type() != Coupon.Type.PERCENT) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "A maximum discount only applies to percentage coupons");
        }
        // whole seconds: the database keeps microseconds, and a rounded-up start would look "not yet active"
        Instant starts = (in.startsAt() == null ? clock.instant() : in.startsAt()).truncatedTo(ChronoUnit.SECONDS);
        Instant ends = in.endsAt() == null ? null : in.endsAt().truncatedTo(ChronoUnit.SECONDS);
        if (ends != null && !ends.isAfter(starts)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "End date must be after the start date");
        }
        c.update(trim(in.description()), in.type(), value,
                in.maxDiscount() == null ? null : Money.round(in.maxDiscount()),
                in.minOrderValue() == null ? Money.ZERO : Money.round(in.minOrderValue()), starts, ends,
                in.usageLimitTotal(), in.usageLimitPerUser() == null ? 1 : in.usageLimitPerUser(),
                in.firstOrderOnly(), in.applicableCategoryIds(), in.status() == null ? defaultStatus : in.status());
    }

    private CouponView view(Coupon c) {
        return new CouponView(c.getId(), c.getCode(), c.getDescription(), c.getType().name(), c.getValue(),
                c.getMaxDiscount(), c.getMinOrderValue(), c.getStartsAt(), c.getEndsAt(), c.getUsageLimitTotal(),
                c.getUsageLimitPerUser(), c.getUsedCount(), c.isFirstOrderOnly(), c.getApplicableCategoryIds(),
                c.getStatus().name(), c.isLiveAt(clock.instant()), c.getVersion() == null ? 0 : c.getVersion());
    }

    public static String normalize(String code) {
        return code == null ? "" : code.strip().toUpperCase(Locale.ROOT);
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
