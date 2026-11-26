package com.foodstore.promotion.api;

import com.foodstore.common.web.PageResponse;
import com.foodstore.promotion.application.CouponService;
import com.foodstore.promotion.application.CouponService.CouponInput;
import com.foodstore.promotion.application.CouponService.CouponView;
import com.foodstore.promotion.domain.Coupon;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/coupons")
@PreAuthorize("hasAuthority('PERM_MARKETING')")
@Tag(name = "Admin coupons")
public class AdminCouponController {

    private final CouponService coupons;

    public AdminCouponController(CouponService coupons) {
        this.coupons = coupons;
    }

    public record CouponRequest(
            @NotBlank @Size(max = 30) String code,
            @Size(max = 200) String description,
            @NotNull Coupon.Type type,
            @PositiveOrZero BigDecimal value,
            @PositiveOrZero BigDecimal maxDiscount,
            @PositiveOrZero BigDecimal minOrderValue,
            Instant startsAt,
            Instant endsAt,
            @Min(1) Integer usageLimitTotal,
            @Min(1) @Max(1000) Integer usageLimitPerUser,
            boolean firstOrderOnly,
            @Size(max = 50) List<UUID> applicableCategoryIds,
            Coupon.Status status) {

        CouponInput toInput() {
            return new CouponInput(code, description, type, value, maxDiscount, minOrderValue, startsAt, endsAt,
                    usageLimitTotal, usageLimitPerUser, firstOrderOnly, applicableCategoryIds, status);
        }
    }

    public record UpdateCouponRequest(@NotNull Long version, @Valid @NotNull CouponRequest coupon) {
    }

    @GetMapping
    public PageResponse<CouponView> list(@RequestParam(required = false) String q,
                                         @RequestParam(required = false) Coupon.Status status,
                                         @RequestParam(required = false) Integer page,
                                         @RequestParam(required = false) Integer size) {
        return coupons.list(q, status, PageResponse.clampPage(page), PageResponse.clampSize(size));
    }

    @GetMapping("/{id}")
    public CouponView get(@PathVariable UUID id) {
        return coupons.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a coupon (PERCENT with optional cap, FLAT, or FREE_SHIPPING)")
    public CouponView create(@Valid @RequestBody CouponRequest body) {
        return coupons.create(body.toInput());
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a coupon (the code can't change); set status DISABLED to switch it off")
    public CouponView update(@PathVariable UUID id, @Valid @RequestBody UpdateCouponRequest body) {
        return coupons.update(id, body.version(), body.coupon().toInput());
    }
}
