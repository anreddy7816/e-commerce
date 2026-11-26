package com.foodstore.checkout;

import com.foodstore.checkout.application.PriceCalculator;
import com.foodstore.checkout.application.PriceCalculator.Discount;
import com.foodstore.checkout.application.PriceCalculator.Input;
import com.foodstore.checkout.application.PriceCalculator.Line;
import com.foodstore.checkout.application.PriceCalculator.PricedLine;
import com.foodstore.checkout.application.PriceCalculator.Result;
import com.foodstore.promotion.application.DiscountType;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PriceCalculatorTest {

    private static final BigDecimal GST5 = new BigDecimal("5");
    private static final BigDecimal GST12 = new BigDecimal("12");
    private static final BigDecimal FEE_GST = new BigDecimal("18");

    private static BigDecimal m(String v) {
        return new BigDecimal(v);
    }

    private static Line line(String price, int qty, BigDecimal rate, boolean eligible) {
        return new Line(UUID.randomUUID(), m(price), qty, rate, eligible);
    }

    private static Result calc(List<Line> lines, Discount d, boolean intra, String delivery, String cod) {
        return PriceCalculator.calculate(new Input(lines, d, intra, m(delivery), m(cod), FEE_GST));
    }

    @Test
    void gstInclusivePriceIsSplitIntoCgstAndSgstForIntraStateSale() {
        Result r = calc(List.of(line("699.00", 2, GST5, false)), null, true, "0", "0");
        PricedLine l = r.lines().get(0);
        assertThat(r.itemsSubtotal()).isEqualByComparingTo("1398.00");
        assertThat(l.tax().taxable()).isEqualByComparingTo("1331.43");   // 1398 × 100/105 = 1331.428…
        assertThat(l.tax().total()).isEqualByComparingTo("66.57");
        assertThat(l.tax().cgst()).isEqualByComparingTo("33.29");        // 66.57 / 2 rounded half-up
        assertThat(l.tax().sgst()).isEqualByComparingTo("33.28");        // remainder, so the halves add up
        assertThat(l.tax().igst()).isEqualByComparingTo("0.00");
        assertThat(r.grandTotal()).isEqualByComparingTo("1398.00");      // tax is inside the price
    }

    @Test
    void interStateSaleUsesIgst() {
        Result r = calc(List.of(line("699.00", 2, GST5, false)), null, false, "0", "0");
        assertThat(r.igstTotal()).isEqualByComparingTo("66.57");
        assertThat(r.cgstTotal()).isEqualByComparingTo("0.00");
        assertThat(r.sgstTotal()).isEqualByComparingTo("0.00");
    }

    @Test
    void percentCouponReducesTaxableValue() {
        // the worked example from docs/04
        Result r = calc(List.of(line("699.00", 2, GST5, true)),
                new Discount(DiscountType.PERCENT, m("10"), null), true, "0", "0");
        assertThat(r.discountTotal()).isEqualByComparingTo("139.80");
        assertThat(r.lines().get(0).netAmount()).isEqualByComparingTo("1258.20");
        assertThat(r.lines().get(0).tax().taxable()).isEqualByComparingTo("1198.29");
        assertThat(r.taxTotal()).isEqualByComparingTo("59.91");
        assertThat(r.grandTotal()).isEqualByComparingTo("1258.20");
    }

    @Test
    void percentCouponIsCappedByMaxDiscount() {
        Result r = calc(List.of(line("1000.00", 3, GST5, true)),
                new Discount(DiscountType.PERCENT, m("10"), m("150")), true, "0", "0");
        assertThat(r.discountTotal()).isEqualByComparingTo("150.00");
    }

    @Test
    void flatCouponNeverExceedsEligibleValue() {
        Result r = calc(List.of(line("80.00", 1, GST5, true), line("500.00", 1, GST5, false)),
                new Discount(DiscountType.FLAT, m("100"), null), true, "0", "0");
        assertThat(r.discountTotal()).isEqualByComparingTo("80.00");
        assertThat(r.lines().get(1).discount()).isEqualByComparingTo("0.00");
        assertThat(r.grandTotal()).isEqualByComparingTo("500.00");
    }

    @Test
    void discountIsSpreadProportionallyAndLastLineTakesTheRoundingRemainder() {
        Result r = calc(List.of(line("100.00", 1, GST5, true), line("100.00", 1, GST5, true),
                line("100.00", 1, GST12, true)), new Discount(DiscountType.FLAT, m("100"), null), true, "0", "0");
        assertThat(r.lines()).extracting(PricedLine::discount)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(m("33.33"), m("33.33"), m("33.34"));
        assertThat(r.discountTotal()).isEqualByComparingTo("100.00");
    }

    @Test
    void onlyEligibleLinesAreDiscounted() {
        Result r = calc(List.of(line("400.00", 1, GST5, true), line("600.00", 1, GST5, false)),
                new Discount(DiscountType.PERCENT, m("50"), null), true, "0", "0");
        assertThat(r.discountTotal()).isEqualByComparingTo("200.00");
        assertThat(r.lines().get(0).discount()).isEqualByComparingTo("200.00");
        assertThat(r.lines().get(1).discount()).isEqualByComparingTo("0.00");
    }

    @Test
    void freeShippingCouponZeroesDeliveryButNotCodFee() {
        Result r = calc(List.of(line("300.00", 1, GST5, true)), new Discount(DiscountType.FREE_SHIPPING, m("0"), null),
                true, "60", "40");
        assertThat(r.freeShipping()).isTrue();
        assertThat(r.discountTotal()).isEqualByComparingTo("0.00");
        assertThat(r.deliveryFee()).isEqualByComparingTo("0.00");
        assertThat(r.codFee()).isEqualByComparingTo("40.00");
        assertThat(r.grandTotal()).isEqualByComparingTo("340.00");
    }

    @Test
    void feesCarryTheirOwnGstAndAddToTheTotal() {
        Result r = calc(List.of(line("210.00", 1, GST5, false)), null, true, "40", "0");
        assertThat(r.feeTax().taxable()).isEqualByComparingTo("33.90");   // 40 × 100/118
        assertThat(r.feeTax().cgst()).isEqualByComparingTo("3.05");
        assertThat(r.feeTax().sgst()).isEqualByComparingTo("3.05");
        assertThat(r.taxTotal()).isEqualByComparingTo("16.10");           // 10.00 on goods + 6.10 on the fee
        assertThat(r.grandTotal()).isEqualByComparingTo("250.00");
    }

    @Test
    void zeroRatedItemsHaveNoTax() {
        Result r = calc(List.of(line("250.00", 2, BigDecimal.ZERO, false)), null, true, "0", "0");
        assertThat(r.taxTotal()).isEqualByComparingTo("0.00");
        assertThat(r.taxableTotal()).isEqualByComparingTo("500.00");
    }

    /** Invariants over many random baskets: nothing is lost or created by rounding. */
    @Test
    void invariantsHoldForRandomBaskets() {
        Random random = new Random(42);
        BigDecimal[] rates = {BigDecimal.ZERO, GST5, GST12, FEE_GST};
        for (int run = 0; run < 2000; run++) {
            List<Line> lines = new ArrayList<>();
            int n = 1 + random.nextInt(6);
            for (int i = 0; i < n; i++) {
                String price = (1 + random.nextInt(2000)) + "." + String.format("%02d", random.nextInt(100));
                lines.add(line(price, 1 + random.nextInt(20), rates[random.nextInt(rates.length)], random.nextBoolean()));
            }
            Discount d = switch (random.nextInt(4)) {
                case 0 -> null;
                case 1 -> new Discount(DiscountType.PERCENT, BigDecimal.valueOf(1 + random.nextInt(100)),
                        random.nextBoolean() ? null : BigDecimal.valueOf(random.nextInt(500)));
                case 2 -> new Discount(DiscountType.FLAT, BigDecimal.valueOf(random.nextInt(3000)), null);
                default -> new Discount(DiscountType.FREE_SHIPPING, BigDecimal.ZERO, null);
            };
            Result r = calc(lines, d, random.nextBoolean(), String.valueOf(random.nextInt(100)),
                    String.valueOf(random.nextInt(60)));

            BigDecimal sharesSum = BigDecimal.ZERO;
            BigDecimal netSum = BigDecimal.ZERO;
            for (PricedLine l : r.lines()) {
                assertThat(l.discount().signum()).isGreaterThanOrEqualTo(0);
                assertThat(l.discount()).isLessThanOrEqualTo(l.lineTotal());
                assertThat(l.tax().taxable().add(l.tax().total())).isEqualByComparingTo(l.netAmount());
                sharesSum = sharesSum.add(l.discount());
                netSum = netSum.add(l.netAmount());
            }
            assertThat(sharesSum).isEqualByComparingTo(r.discountTotal());
            assertThat(r.grandTotal()).isEqualByComparingTo(netSum.add(r.deliveryFee()).add(r.codFee()));
            assertThat(r.taxableTotal().add(r.taxTotal())).isEqualByComparingTo(r.grandTotal());
            assertThat(r.grandTotal().signum()).isGreaterThanOrEqualTo(0);
            assertThat(r.grandTotal().scale()).isEqualTo(2);
        }
    }
}
