package com.foodstore.order;

import com.foodstore.support.OrderFixtures;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real parallel checkouts against PostgreSQL: row locks, not luck, must stop overselling and coupon over-use.
 * Each request runs on its own thread with its own transaction; a latch releases them together.
 */
class OrderConcurrencyIT extends OrderFixtures {

    private static final int THREADS = 8;

    /** Runs the calls at the same moment and returns the HTTP statuses. */
    private List<Integer> race(List<Callable<Integer>> calls) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> call : calls) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : futures) {
                statuses.add(f.get());
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    private static String phone(int i) {
        return "98765" + String.format("%05d", 43210 + i);
    }

    @Test
    void parallelCheckoutsCantOversellTheLastUnits() throws Exception {
        // 3 honey left; 8 customers try to buy 1 each at the same moment (online: reserve only)
        List<Callable<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            final int n = i;
            calls.add(() -> placeOrder(guestOrder(List.of(item(honey, 1)), "ONLINE", phone(n)),
                    UUID.randomUUID().toString()).getResponse().getStatus());
        }
        List<Integer> statuses = race(calls);

        assertThat(statuses).containsOnly(201, 409);
        assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(3);
        assertThat(reserved(honey)).isEqualTo(3);
        assertThat(sellable(honey)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from orders", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("select count(*) from stock_reservations where status = 'ACTIVE'",
                Integer.class)).isEqualTo(3);
    }

    @Test
    void parallelCodCheckoutsCommitExactlyTheAvailableStock() throws Exception {
        // 3 honey; each customer wants 2 → only one can succeed, the batch never goes negative
        List<Callable<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            final int n = i;
            calls.add(() -> placeOrder(guestOrder(List.of(item(honey, 2), item(ghee, 1)), "COD", phone(n)),
                    UUID.randomUUID().toString()).getResponse().getStatus());
        }
        List<Integer> statuses = race(calls);

        assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(1);
        assertThat(onHand(honey)).isEqualTo(1);
        assertThat(onHand(ghee)).isEqualTo(9);
        assertThat(reserved(honey)).isZero();
    }

    @Test
    void couponTotalLimitHoldsUnderParallelCheckouts() throws Exception {
        Map<String, Object> c = coupon("TWOONLY", "FLAT", "20");
        c.put("usageLimitTotal", 2);
        createCoupon(c);
        List<Callable<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            final int n = i;
            calls.add(() -> {
                Map<String, Object> body = guestOrder(List.of(item(ghee, 1)), "COD", phone(n));
                body.put("couponCode", "TWOONLY");
                return placeOrder(body, UUID.randomUUID().toString()).getResponse().getStatus();
            });
        }
        List<Integer> statuses = race(calls);

        assertThat(statuses).containsOnly(201, 422);
        assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(2);
        assertThat(jdbc.queryForObject("select used_count from coupons where code = 'TWOONLY'", Integer.class))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from coupon_redemptions where status <> 'RELEASED'",
                Integer.class)).isEqualTo(2);
        // the failed checkouts reserved no stock
        assertThat(onHand(ghee)).isEqualTo(8);
    }

    @Test
    void perCustomerCouponLimitHoldsWhenTheSameCustomerChecksOutTwiceAtOnce() throws Exception {
        createCoupon(coupon("ONCEEACH", "FLAT", "20"));
        List<Callable<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            calls.add(() -> {
                Map<String, Object> body = guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE);
                body.put("couponCode", "ONCEEACH");
                return placeOrder(body, UUID.randomUUID().toString()).getResponse().getStatus();
            });
        }
        List<Integer> statuses = race(calls);
        assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select used_count from coupons", Integer.class)).isEqualTo(1);
    }

    @Test
    void parallelRequestsWithTheSameIdempotencyKeyPlaceOneOrder() throws Exception {
        Map<String, Object> body = guestOrder(List.of(item(ghee, 1)), "COD", GUEST_PHONE);
        String key = UUID.randomUUID().toString();
        List<Callable<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            calls.add(() -> placeOrder(body, key).getResponse().getStatus());
        }
        assertThat(race(calls)).containsOnly(201);
        assertThat(jdbc.queryForObject("select count(*) from orders", Integer.class)).isEqualTo(1);
        assertThat(onHand(ghee)).isEqualTo(9);
    }
}
