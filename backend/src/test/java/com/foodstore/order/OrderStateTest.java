package com.foodstore.order;

import com.foodstore.common.error.ApiException;
import com.foodstore.inventory.domain.InventoryBatch;
import com.foodstore.order.domain.Order;
import com.foodstore.payment.domain.Payment;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** State-transition rules of orders, payment attempts and batches (docs/03 §1), without a database. */
class OrderStateTest {

    private static final Instant NOW = Instant.parse("2026-11-27T10:00:00Z");

    private static Order order(Order.PaymentMethod method) {
        BigDecimal z = BigDecimal.ZERO.setScale(2);
        BigDecimal total = new BigDecimal("490.00");
        return new Order("FS-2026-000001", null, "Asha", "a@example.com", "+919876543210", "hash", method,
                new Order.Address("Asha", "+919876543210", "1 Lane", null, null, "Hyderabad", "TS", "500001"),
                new Order.Amounts(new BigDecimal("450.00"), z, new BigDecimal("40.00"), z, new BigDecimal("462.48"),
                        new BigDecimal("13.76"), new BigDecimal("13.76"), z, new BigDecimal("27.52"), total),
                null, true, null, NOW, method == Order.PaymentMethod.ONLINE ? NOW.plusSeconds(900) : null);
    }

    @Test
    void codStartsConfirmedOnlineStartsPending() {
        Order cod = order(Order.PaymentMethod.COD);
        assertThat(cod.getStatus()).isEqualTo(Order.Status.CONFIRMED);
        assertThat(cod.getPaymentStatus()).isEqualTo(Order.PaymentStatus.NOT_REQUIRED);
        assertThat(cod.getCodStatus()).isEqualTo(Order.CodStatus.PENDING_COLLECTION);
        Order online = order(Order.PaymentMethod.ONLINE);
        assertThat(online.getStatus()).isEqualTo(Order.Status.PENDING_PAYMENT);
        assertThat(online.getPaymentStatus()).isEqualTo(Order.PaymentStatus.PENDING);
        assertThat(online.getCodStatus()).isEqualTo(Order.CodStatus.NOT_APPLICABLE);
    }

    @Test
    void codOrdersCantRecordOnlinePayments() {
        assertThatThrownBy(() -> order(Order.PaymentMethod.COD).confirmPayment(UUID.randomUUID(), NOW))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void onlyTimedOutOrdersCanBeRevivedByAPayment() {
        Order timedOut = order(Order.PaymentMethod.ONLINE);
        timedOut.cancel(Order.CancelReason.PAYMENT_TIMEOUT, null, Order.Actor.SYSTEM, NOW);
        timedOut.confirmPayment(UUID.randomUUID(), NOW);
        assertThat(timedOut.getStatus()).isEqualTo(Order.Status.CONFIRMED);
        assertThat(timedOut.getCancelReason()).isNull();

        Order cancelledByCustomer = order(Order.PaymentMethod.ONLINE);
        cancelledByCustomer.cancel(Order.CancelReason.CUSTOMER_REQUEST, null, Order.Actor.CUSTOMER, NOW);
        assertThatThrownBy(() -> cancelledByCustomer.confirmPayment(UUID.randomUUID(), NOW))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void cancelledOrdersCantBeCancelledAgain() {
        Order o = order(Order.PaymentMethod.COD);
        o.cancel(Order.CancelReason.ADMIN, null, Order.Actor.ADMIN, NOW);
        assertThat(o.getCodStatus()).isEqualTo(Order.CodStatus.NOT_COLLECTED);
        assertThat(o.customerCancellable()).isFalse();
        assertThatThrownBy(() -> o.cancel(Order.CancelReason.ADMIN, null, Order.Actor.ADMIN, NOW))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void refundsDrivePaymentStatus() {
        Order o = order(Order.PaymentMethod.ONLINE);
        o.confirmPayment(UUID.randomUUID(), NOW);
        o.applyRefunded(new BigDecimal("100.00"));
        assertThat(o.getPaymentStatus()).isEqualTo(Order.PaymentStatus.PARTIALLY_REFUNDED);
        o.applyRefunded(new BigDecimal("490.00"));
        assertThat(o.getPaymentStatus()).isEqualTo(Order.PaymentStatus.REFUNDED);
    }

    @Test
    void paymentAttemptsOnlyMoveForwardButACaptureAlwaysWins() {
        Payment p = new Payment(UUID.randomUUID(), "MOCK", "order_1", new BigDecimal("490.00"));
        assertThat(p.capture(NOW)).isTrue();
        assertThat(p.authorize(NOW)).isFalse();
        assertThat(p.fail("X", "late failure", NOW)).isFalse();
        assertThat(p.getStatus()).isEqualTo(Payment.Status.CAPTURED);

        Payment q = new Payment(UUID.randomUUID(), "MOCK", "order_1", new BigDecimal("490.00"));
        assertThat(q.fail("X", "declined", NOW)).isTrue();
        assertThat(q.authorize(NOW)).isFalse();
        assertThat(q.capture(NOW)).isTrue();   // e.g. UPI reported failed, then succeeded
        assertThat(q.getFailureReason()).isNull();
    }

    @Test
    void batchReservationArithmetic() {
        InventoryBatch b = new InventoryBatch(UUID.randomUUID(), "B1", null, LocalDate.of(2027, 6, 1),
                LocalDate.of(2026, 11, 1), null, 5);
        b.reserve(3);
        assertThat(b.available()).isEqualTo(2);
        assertThatThrownBy(() -> b.reserve(3)).isInstanceOf(IllegalStateException.class);
        b.releaseReserved(1);
        b.commitReserved(2);
        assertThat(b.getQtyOnHand()).isEqualTo(3);
        assertThat(b.getQtyReserved()).isZero();
        b.reserve(3);
        b.commitReserved(3);
        assertThat(b.getStatus()).isEqualTo(InventoryBatch.Status.DEPLETED);
        assertThat(b.returnUnits(2)).isTrue();
        assertThat(b.getStatus()).isEqualTo(InventoryBatch.Status.ACTIVE);
        assertThat(b.getQtyOnHand()).isEqualTo(2);
    }

    @Test
    void releasingUnitsOfAnExpiredBatchWritesThemOff() {
        InventoryBatch b = new InventoryBatch(UUID.randomUUID(), "B2", null, LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 11, 1), null, 5);
        b.reserve(2);
        assertThat(b.expire()).isEqualTo(3);   // unreserved units written off at expiry
        b.releaseReserved(2);
        assertThat(b.getQtyOnHand()).isZero();
        assertThat(b.returnUnits(1)).isFalse();
    }
}
