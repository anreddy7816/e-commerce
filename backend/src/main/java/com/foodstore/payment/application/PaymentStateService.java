package com.foodstore.payment.application;

import com.foodstore.common.money.Money;
import com.foodstore.order.application.OrderService;
import com.foodstore.order.application.OrderService.CaptureOutcome;
import com.foodstore.payment.application.PaymentGateway.ProviderPayment;
import com.foodstore.payment.domain.Payment;
import com.foodstore.payment.domain.Refund;
import com.foodstore.payment.infra.PaymentRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies what the provider says about a payment — from a webhook, the Checkout callback (after an API fetch)
 * or reconciliation — always through this one method, so every path behaves the same. Idempotent: applying
 * the same report twice changes nothing; out-of-order reports never move a payment backwards.
 */
@Service
public class PaymentStateService {

    private static final Logger log = LoggerFactory.getLogger(PaymentStateService.class);

    private final PaymentRepository payments;
    private final PaymentGateway gateway;
    private final OrderService orders;
    private final RefundService refunds;
    private final Clock clock;

    public PaymentStateService(PaymentRepository payments, PaymentGateway gateway, OrderService orders,
                               RefundService refunds, Clock clock) {
        this.payments = payments;
        this.gateway = gateway;
        this.orders = orders;
        this.refunds = refunds;
        this.clock = clock;
    }

    public enum Result { IGNORED_UNKNOWN_ORDER, NO_CHANGE, AUTHORIZED, FAILED, CAPTURED, AMOUNT_MISMATCH }

    @Transactional
    public Result apply(ProviderPayment p) {
        if (p.orderId() == null || p.id() == null) {
            return Result.IGNORED_UNKNOWN_ORDER;
        }
        List<Payment> attempts = payments.lockByProviderOrder(gateway.provider(), p.orderId());
        if (attempts.isEmpty()) {
            log.warn("Provider payment {} refers to unknown provider order {}; ignored", p.id(), p.orderId());
            return Result.IGNORED_UNKNOWN_ORDER;
        }
        Payment row = attemptFor(p, attempts);
        Instant now = clock.instant();
        String status = p.status() == null ? "" : p.status();
        return switch (status) {
            case "authorized" -> row.authorize(now) ? Result.AUTHORIZED : Result.NO_CHANGE;
            case "failed" -> {
                if (!row.fail(p.errorCode(), p.errorDescription(), now)) {
                    yield Result.NO_CHANGE;
                }
                orders.onPaymentFailed(row.getOrderId());
                yield Result.FAILED;
            }
            // "refunded" means it was captured first; refunds themselves are tracked in the refunds table
            case "captured", "refunded" -> captured(row, p, now);
            default -> Result.NO_CHANGE;
        };
    }

    private Result captured(Payment row, ProviderPayment p, Instant now) {
        boolean amountOk = "INR".equalsIgnoreCase(p.currency()) && p.amountPaise() == Money.toPaise(row.getAmount());
        if (!amountOk) {
            if (row.capture(now)) {
                row.flag("AMOUNT_MISMATCH: provider reported " + p.amountPaise() + " " + p.currency());
                log.error("Payment {} captured {} {} but expected {} INR for order {} — needs manual review",
                        p.id(), p.amountPaise(), p.currency(), Money.toPaise(row.getAmount()), row.getOrderId());
            }
            return Result.AMOUNT_MISMATCH;
        }
        row.capture(now);
        payments.flush();
        BigDecimal amount = row.getAmount();
        CaptureOutcome outcome = orders.onPaymentCaptured(row.getOrderId(), row.getId(), amount);
        switch (outcome) {
            case DUPLICATE_PAYMENT -> refundOnce(row, Refund.Type.DUPLICATE_PAYMENT,
                    "Second payment for an order that was already paid");
            case ORDER_CANCELLED -> refundOnce(row, Refund.Type.LATE_PAYMENT,
                    "Payment received after the order was cancelled");
            case AMOUNT_MISMATCH -> row.flag("AMOUNT_MISMATCH: order total differs from the payment amount");
            default -> {
            }
        }
        return outcome == CaptureOutcome.AMOUNT_MISMATCH ? Result.AMOUNT_MISMATCH : Result.CAPTURED;
    }

    private void refundOnce(Payment row, Refund.Type type, String reason) {
        if (!refunds.existsForPayment(row.getId())) {
            refunds.createApproved(row.getOrderId(), row.getId(), type, row.getAmount(), reason);
            log.warn("Refund needed for payment {} of order {}: {}", row.getProviderPaymentId(), row.getOrderId(),
                    reason);
        }
    }

    /** The row for this provider payment id: existing, the unused attempt, or a new attempt on the same order. */
    private Payment attemptFor(ProviderPayment p, List<Payment> attempts) {
        Optional<Payment> known = attempts.stream().filter(a -> p.id().equals(a.getProviderPaymentId())).findFirst();
        if (known.isPresent()) {
            return known.get();
        }
        Payment row = attempts.stream().filter(a -> a.getProviderPaymentId() == null).findFirst()
                .orElseGet(() -> payments.save(attempts.get(0).newAttempt()));
        row.attach(p.id(), p.method());
        return row;
    }
}
