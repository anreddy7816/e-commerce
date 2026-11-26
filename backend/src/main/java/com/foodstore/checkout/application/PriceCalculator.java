package com.foodstore.checkout.application;

import com.foodstore.common.money.Money;
import com.foodstore.promotion.application.DiscountType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Pure order arithmetic (no I/O), see docs/03 §2. Prices include GST; tax is back-calculated per line
 * after the discount. Every amount is rounded to paise per line; totals are sums of rounded lines.
 */
public final class PriceCalculator {

    private PriceCalculator() {
    }

    public record Line(UUID variantId, BigDecimal unitPrice, int qty, BigDecimal gstRate, boolean couponEligible) {
    }

    /** Coupon discount rule; {@code maxDiscount} caps PERCENT coupons only. */
    public record Discount(DiscountType type, BigDecimal value, BigDecimal maxDiscount) {
    }

    /**
     * @param intraState  shipping state equals seller state → CGST + SGST, otherwise IGST
     * @param deliveryFee GST-inclusive delivery fee (already 0 if not applicable)
     * @param codFee      GST-inclusive COD fee (0 unless paying cash on delivery)
     * @param feeGstRate  GST rate included in the fees
     */
    public record Input(List<Line> lines, Discount discount, boolean intraState, BigDecimal deliveryFee,
                        BigDecimal codFee, BigDecimal feeGstRate) {
    }

    public record Tax(BigDecimal taxable, BigDecimal cgst, BigDecimal sgst, BigDecimal igst) {

        public BigDecimal total() {
            return cgst.add(sgst).add(igst);
        }
    }

    public record PricedLine(UUID variantId, int qty, BigDecimal unitPrice, BigDecimal lineTotal,
                             BigDecimal discount, BigDecimal netAmount, BigDecimal gstRate, Tax tax) {
    }

    public record Result(List<PricedLine> lines, BigDecimal itemsSubtotal, BigDecimal discountTotal,
                         boolean freeShipping, BigDecimal deliveryFee, BigDecimal codFee, Tax feeTax,
                         BigDecimal taxableTotal, BigDecimal cgstTotal, BigDecimal sgstTotal, BigDecimal igstTotal,
                         BigDecimal taxTotal, BigDecimal grandTotal) {
    }

    public static Result calculate(Input in) {
        List<BigDecimal> lineTotals = new ArrayList<>();
        BigDecimal subtotal = Money.ZERO;
        BigDecimal eligibleSubtotal = Money.ZERO;
        for (Line l : in.lines()) {
            BigDecimal total = Money.times(l.unitPrice(), l.qty());
            lineTotals.add(total);
            subtotal = subtotal.add(total);
            if (l.couponEligible()) {
                eligibleSubtotal = eligibleSubtotal.add(total);
            }
        }

        boolean freeShipping = in.discount() != null && in.discount().type() == DiscountType.FREE_SHIPPING;
        List<BigDecimal> shares = allocate(discountAmount(in.discount(), eligibleSubtotal), in.lines(), lineTotals,
                eligibleSubtotal);
        BigDecimal discountTotal = shares.stream().reduce(Money.ZERO, BigDecimal::add);

        List<PricedLine> priced = new ArrayList<>();
        BigDecimal taxable = Money.ZERO;
        BigDecimal cgst = Money.ZERO;
        BigDecimal sgst = Money.ZERO;
        BigDecimal igst = Money.ZERO;
        for (int i = 0; i < in.lines().size(); i++) {
            Line l = in.lines().get(i);
            BigDecimal net = lineTotals.get(i).subtract(shares.get(i));
            BigDecimal rate = l.gstRate() == null ? BigDecimal.ZERO : l.gstRate();
            Tax tax = taxOf(net, rate, in.intraState());
            priced.add(new PricedLine(l.variantId(), l.qty(), Money.round(l.unitPrice()), lineTotals.get(i),
                    shares.get(i), net, rate, tax));
            taxable = taxable.add(tax.taxable());
            cgst = cgst.add(tax.cgst());
            sgst = sgst.add(tax.sgst());
            igst = igst.add(tax.igst());
        }

        BigDecimal delivery = freeShipping || in.deliveryFee() == null ? Money.ZERO : Money.round(in.deliveryFee());
        BigDecimal cod = in.codFee() == null ? Money.ZERO : Money.round(in.codFee());
        Tax feeTax = taxOf(delivery.add(cod), in.feeGstRate() == null ? BigDecimal.ZERO : in.feeGstRate(),
                in.intraState());
        taxable = taxable.add(feeTax.taxable());
        cgst = cgst.add(feeTax.cgst());
        sgst = sgst.add(feeTax.sgst());
        igst = igst.add(feeTax.igst());

        BigDecimal grand = subtotal.subtract(discountTotal).add(delivery).add(cod);
        return new Result(priced, subtotal, discountTotal, freeShipping, delivery, cod, feeTax, taxable, cgst, sgst,
                igst, cgst.add(sgst).add(igst), grand);
    }

    static BigDecimal discountAmount(Discount d, BigDecimal eligibleSubtotal) {
        if (d == null || eligibleSubtotal.signum() == 0) {
            return Money.ZERO;
        }
        return switch (d.type()) {
            case PERCENT -> {
                BigDecimal amount = Money.percentOf(eligibleSubtotal, d.value());
                if (d.maxDiscount() != null) {
                    amount = Money.min(amount, Money.round(d.maxDiscount()));
                }
                yield Money.min(amount, eligibleSubtotal);
            }
            case FLAT -> Money.min(Money.round(d.value()), eligibleSubtotal);
            case FREE_SHIPPING -> Money.ZERO;
        };
    }

    /**
     * Spreads the discount over eligible lines in proportion to their value. The last eligible line takes the
     * rounding remainder so the shares add up exactly; no share exceeds its line.
     */
    static List<BigDecimal> allocate(BigDecimal discount, List<Line> lines, List<BigDecimal> lineTotals,
                                     BigDecimal eligibleSubtotal) {
        List<BigDecimal> shares = new ArrayList<>();
        int lastEligible = -1;
        for (int i = 0; i < lines.size(); i++) {
            shares.add(Money.ZERO);
            if (lines.get(i).couponEligible()) {
                lastEligible = i;
            }
        }
        if (discount.signum() == 0 || lastEligible < 0) {
            return shares;
        }
        BigDecimal assigned = Money.ZERO;
        for (int i = 0; i < lines.size(); i++) {
            if (!lines.get(i).couponEligible()) {
                continue;
            }
            BigDecimal share;
            if (i == lastEligible) {
                share = discount.subtract(assigned);
            } else {
                share = discount.multiply(lineTotals.get(i)).divide(eligibleSubtotal, 2, RoundingMode.HALF_UP);
            }
            share = Money.min(share.max(Money.ZERO), lineTotals.get(i));
            shares.set(i, share);
            assigned = assigned.add(share);
        }
        return shares;
    }

    /** GST contained in a tax-inclusive amount, split CGST/SGST (intra-state) or IGST (inter-state). */
    static Tax taxOf(BigDecimal gross, BigDecimal ratePercent, boolean intraState) {
        BigDecimal taxable = Money.taxableFromInclusive(gross, ratePercent);
        BigDecimal tax = gross.subtract(taxable);
        if (intraState) {
            BigDecimal cgst = tax.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
            return new Tax(taxable, cgst, tax.subtract(cgst), Money.ZERO);
        }
        return new Tax(taxable, Money.ZERO, Money.ZERO, tax);
    }
}
