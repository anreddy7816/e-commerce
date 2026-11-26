package com.foodstore.checkout.application;

import com.foodstore.catalog.application.VariantLookup;
import com.foodstore.catalog.application.VariantLookup.VariantInfo;
import com.foodstore.checkout.application.PriceCalculator.Discount;
import com.foodstore.checkout.application.PriceCalculator.Line;
import com.foodstore.checkout.application.PriceCalculator.Result;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.error.ErrorCode;
import com.foodstore.common.geo.IndianState;
import com.foodstore.common.money.Money;
import com.foodstore.common.settings.StoreSettings;
import com.foodstore.common.util.PhoneNumbers;
import com.foodstore.customer.application.AddressService;
import com.foodstore.promotion.application.CouponService;
import com.foodstore.promotion.application.CouponService.CouponCheck;
import com.foodstore.promotion.application.CouponService.CouponContext;
import com.foodstore.promotion.application.CouponService.CouponLine;
import com.foodstore.shipping.application.DeliveryService;
import com.foodstore.shipping.application.DeliveryService.Destination;
import com.foodstore.shipping.application.DeliveryService.Fees;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Server-side checkout pricing: the single place that turns items + destination + coupon + payment method
 * into amounts. Order placement (M4) re-runs exactly this; client-side totals are never trusted.
 */
@Service
public class QuoteService {

    public static final int MAX_LINES = 50;
    public static final int MAX_QTY = 20;

    private final VariantLookup variants;
    private final CouponService coupons;
    private final DeliveryService delivery;
    private final AddressService addresses;
    private final StoreSettings settings;

    public QuoteService(VariantLookup variants, CouponService coupons, DeliveryService delivery,
                        AddressService addresses, StoreSettings settings) {
        this.variants = variants;
        this.coupons = coupons;
        this.delivery = delivery;
        this.addresses = addresses;
        this.settings = settings;
    }

    public enum PaymentMethod { ONLINE, COD }

    public record Item(UUID variantId, int qty) {
    }

    /**
     * Destination: a saved address ({@code addressId}, signed-in only), an address typed at checkout
     * ({@code stateCode} + {@code pincode}) or just a {@code pincode} (cart page estimate). All optional.
     */
    public record QuoteRequest(List<Item> items, UUID userId, UUID addressId, String stateCode, String pincode,
                               String couponCode, PaymentMethod paymentMethod, String guestPhone) {
    }

    public record QuoteLine(UUID variantId, UUID productId, String sku, String productName, String variantName,
                            String thumbUrl, int qty, BigDecimal mrp, BigDecimal unitPrice, BigDecimal lineTotal,
                            BigDecimal discount, BigDecimal taxableValue, BigDecimal gstRate, BigDecimal cgst,
                            BigDecimal sgst, BigDecimal igst, BigDecimal netAmount) {
    }

    public record CouponStatus(String code, boolean applied, String rejection, String message,
                               BigDecimal discount, boolean freeShipping) {
    }

    public record DeliveryInfo(String pincode, String stateCode, String city, boolean serviceable,
                               Integer estimatedDaysMin, Integer estimatedDaysMax) {
    }

    public record CodInfo(boolean available, String reason, BigDecimal fee) {
    }

    /**
     * @param shippingCalculated false when no destination was given — delivery fee and COD are then unknown and
     *                           tax is estimated as an intra-state sale
     */
    public record Quote(List<QuoteLine> lines, BigDecimal itemsSubtotal, BigDecimal discountTotal,
                        BigDecimal deliveryFee, BigDecimal codFee, BigDecimal taxTotal, BigDecimal cgstTotal,
                        BigDecimal sgstTotal, BigDecimal igstTotal, BigDecimal grandTotal, boolean shippingCalculated,
                        boolean intraState, String paymentMethod, CouponStatus coupon, DeliveryInfo delivery,
                        CodInfo cod, BigDecimal savingsVsMrp) {
    }

    /** Everything order placement needs, besides the public quote. */
    public record Priced(Quote quote, Result result, CouponCheck couponCheck, Destination destination,
                         Map<UUID, VariantInfo> variants) {
    }

    @Transactional(readOnly = true)
    public Quote quote(QuoteRequest req) {
        return price(req).quote();
    }

    @Transactional(readOnly = true)
    public Priced price(QuoteRequest req) {
        Map<UUID, Integer> items = mergeItems(req.items());
        Map<UUID, VariantInfo> info = variants.findAll(items.keySet());
        checkAvailability(items, info);

        String phone = req.guestPhone() == null || req.guestPhone().isBlank() ? null
                : PhoneNumbers.normalize(req.guestPhone());
        Destination destination = resolveDestination(req);
        String sellerState = settings.sellerStateCode();
        boolean intraState = destination == null || destination.stateCode().equalsIgnoreCase(sellerState);

        // coupon eligibility is checked on the undiscounted item subtotal
        BigDecimal itemsSubtotal = Money.ZERO;
        List<CouponLine> couponLines = new ArrayList<>();
        for (var e : items.entrySet()) {
            VariantInfo v = info.get(e.getKey());
            itemsSubtotal = itemsSubtotal.add(Money.times(v.price(), e.getValue()));
            couponLines.add(new CouponLine(v.variantId(), v.categoryPath()));
        }
        CouponCheck couponCheck = null;
        Discount discount = null;
        if (req.couponCode() != null && !req.couponCode().isBlank()) {
            couponCheck = coupons.check(new CouponContext(req.couponCode(), itemsSubtotal, couponLines, req.userId(),
                    phone));
            if (couponCheck.applied()) {
                discount = new Discount(couponCheck.type(), couponCheck.value(), couponCheck.maxDiscount());
            }
        }
        final CouponCheck check = couponCheck;
        List<Line> lines = items.entrySet().stream().map(e -> {
            VariantInfo v = info.get(e.getKey());
            boolean eligible = check != null && check.applied() && check.eligibleVariantIds().contains(v.variantId());
            return new Line(v.variantId(), v.price(), e.getValue(), v.gstRate(), eligible);
        }).toList();
        BigDecimal feeRate = settings.shippingGstRate();

        // first pass: discount only (delivery tiers depend on the discounted value)
        Result base = PriceCalculator.calculate(new PriceCalculator.Input(lines, discount, intraState, Money.ZERO,
                Money.ZERO, feeRate));
        BigDecimal deliveryFee = null;
        CodInfo cod = new CodInfo(false, "Enter a delivery PIN code to check cash on delivery", null);
        BigDecimal codFee = Money.ZERO;
        if (destination != null) {
            BigDecimal discountedValue = base.itemsSubtotal().subtract(base.discountTotal());
            Fees fees = delivery.fees(destination.zone(), discountedValue);
            deliveryFee = base.freeShipping() ? Money.ZERO : fees.deliveryFee();
            BigDecimal codTotal = discountedValue.add(deliveryFee).add(fees.codFee());
            cod = codEligibility(destination, codTotal, fees.codFee());
            if (req.paymentMethod() == PaymentMethod.COD) {
                if (!cod.available()) {
                    throw new ApiException(ErrorCode.COD_NOT_AVAILABLE, cod.reason());
                }
                codFee = fees.codFee();
            }
        } else if (req.paymentMethod() == PaymentMethod.COD) {
            throw new ApiException(ErrorCode.COD_NOT_AVAILABLE, "A delivery address is needed for cash on delivery");
        }

        Result result = PriceCalculator.calculate(new PriceCalculator.Input(lines, discount, intraState,
                deliveryFee == null ? Money.ZERO : deliveryFee, codFee, feeRate));
        return new Priced(toQuote(result, info, req, couponCheck, destination, deliveryFee, cod, intraState),
                result, couponCheck, destination, info);
    }

    // ------------------------------------------------------------------ steps

    private static Map<UUID, Integer> mergeItems(List<Item> raw) {
        if (raw == null || raw.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Add at least one item");
        }
        Map<UUID, Integer> merged = new LinkedHashMap<>();
        for (Item i : raw) {
            if (i.variantId() == null || i.qty() < 1) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "Each item needs a variant and a quantity ≥ 1");
            }
            merged.merge(i.variantId(), i.qty(), Integer::sum);
        }
        if (merged.size() > MAX_LINES) {
            throw new ApiException(ErrorCode.LIMIT_EXCEEDED, "At most " + MAX_LINES + " different items per order");
        }
        merged.forEach((id, qty) -> {
            if (qty > MAX_QTY) {
                throw new ApiException(ErrorCode.LIMIT_EXCEEDED, "At most " + MAX_QTY + " units of an item per order");
            }
        });
        return merged;
    }

    /** All problems at once, so the customer can fix the cart in one go. */
    private static void checkAvailability(Map<UUID, Integer> items, Map<UUID, VariantInfo> info) {
        List<Map<String, Object>> unavailable = new ArrayList<>();
        List<Map<String, Object>> short_ = new ArrayList<>();
        items.forEach((id, qty) -> {
            VariantInfo v = info.get(id);
            if (v == null || !v.purchasable()) {
                unavailable.add(Map.of("variantId", id.toString()));
            } else if (qty > v.available()) {
                short_.add(Map.of("variantId", id.toString(), "requested", qty, "available", v.available()));
            }
        });
        if (!unavailable.isEmpty()) {
            throw new ApiException(ErrorCode.PRODUCT_UNAVAILABLE, "Some items are no longer available",
                    Map.of("items", unavailable));
        }
        if (!short_.isEmpty()) {
            throw new ApiException(ErrorCode.OUT_OF_STOCK, "Some items don't have enough stock",
                    Map.of("items", short_));
        }
    }

    private Destination resolveDestination(QuoteRequest req) {
        String pincode = req.pincode();
        String state = req.stateCode();
        if (req.addressId() != null) {
            if (req.userId() == null) {
                throw new ApiException(ErrorCode.UNAUTHENTICATED, "Sign in to use a saved address");
            }
            var address = addresses.get(req.userId(), req.addressId());
            pincode = address.pincode();
            state = address.stateCode();
        }
        if (pincode == null || pincode.isBlank()) {
            return null;
        }
        final String pin = pincode.strip();
        Destination d = delivery.destination(pin).orElseThrow(() -> new ApiException(
                ErrorCode.PINCODE_NOT_SERVICEABLE, "We don't deliver to PIN code " + pin + " yet"));
        if (state != null && !state.isBlank()) {
            String normalized = IndianState.fromCode(state)
                    .orElseThrow(() -> new ApiException(ErrorCode.VALIDATION_FAILED, "Unknown state code")).name();
            if (!normalized.equals(d.stateCode())) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED,
                        "PIN code " + d.pincode() + " doesn't belong to the selected state");
            }
        }
        return d;
    }

    private CodInfo codEligibility(Destination d, BigDecimal orderTotal, BigDecimal codFee) {
        if (!settings.codEnabled()) {
            return new CodInfo(false, "Cash on delivery is currently unavailable", null);
        }
        if (!d.codAvailable()) {
            return new CodInfo(false, "Cash on delivery isn't available for this PIN code", null);
        }
        BigDecimal min = settings.codMinOrderValue();
        BigDecimal max = settings.codMaxOrderValue();
        if (orderTotal.compareTo(min) < 0) {
            return new CodInfo(false, "Cash on delivery is available on orders of ₹" + min.toPlainString()
                    + " or more", null);
        }
        if (orderTotal.compareTo(max) > 0) {
            return new CodInfo(false, "Cash on delivery is available on orders up to ₹" + max.toPlainString(), null);
        }
        return new CodInfo(true, null, codFee);
    }

    private static Quote toQuote(Result r, Map<UUID, VariantInfo> info, QuoteRequest req, CouponCheck couponCheck,
                                 Destination d, BigDecimal deliveryFee, CodInfo cod, boolean intraState) {
        BigDecimal savings = Money.ZERO;
        List<QuoteLine> lines = new ArrayList<>();
        for (var l : r.lines()) {
            VariantInfo v = info.get(l.variantId());
            savings = savings.add(Money.times(v.mrp().subtract(v.price()), l.qty()));
            lines.add(new QuoteLine(v.variantId(), v.productId(), v.sku(), v.productName(), v.variantName(),
                    v.thumbUrl(), l.qty(), v.mrp(), l.unitPrice(), l.lineTotal(), l.discount(), l.tax().taxable(),
                    l.gstRate(), l.tax().cgst(), l.tax().sgst(), l.tax().igst(), l.netAmount()));
        }
        CouponStatus coupon = couponCheck == null ? null : new CouponStatus(couponCheck.code(), couponCheck.applied(),
                couponCheck.rejection() == null ? null : couponCheck.rejection().name(), couponCheck.message(),
                r.discountTotal(), r.freeShipping());
        DeliveryInfo deliveryInfo = d == null ? null : new DeliveryInfo(d.pincode(), d.stateCode(), d.city(), true,
                d.deliveryDaysMin(), d.deliveryDaysMax());
        return new Quote(lines, r.itemsSubtotal(), r.discountTotal(), deliveryFee, r.codFee(), r.taxTotal(),
                r.cgstTotal(), r.sgstTotal(), r.igstTotal(),
                r.grandTotal(), d != null, intraState,
                req.paymentMethod() == null ? PaymentMethod.ONLINE.name() : req.paymentMethod().name(), coupon,
                deliveryInfo, cod, savings.add(r.discountTotal()));
    }
}
