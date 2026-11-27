package com.foodstore.payment.application;

import com.foodstore.order.application.PaymentPort;
import com.foodstore.payment.domain.Refund;
import com.foodstore.payment.infra.PaymentRepository;
import com.foodstore.payment.infra.RefundRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The payment module's side of {@link PaymentPort}. */
@Component
class PaymentPortAdapter implements PaymentPort {

    private final PaymentService paymentService;
    private final RefundService refundService;
    private final PaymentRepository payments;
    private final RefundRepository refunds;

    PaymentPortAdapter(PaymentService paymentService, RefundService refundService, PaymentRepository payments,
                       RefundRepository refunds) {
        this.paymentService = paymentService;
        this.refundService = refundService;
        this.payments = payments;
        this.refunds = refunds;
    }

    @Override
    public void reconcile(UUID orderId) {
        paymentService.reconcile(orderId);
    }

    @Override
    public void requestRefund(UUID orderId, UUID paymentId, BigDecimal amount, RefundType type, String reason) {
        refundService.createApproved(orderId, paymentId, Refund.Type.valueOf(type.name()), amount, reason);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PaymentSummary> payments(UUID orderId) {
        return payments.findByOrderIdOrderByCreatedAtAsc(orderId).stream()
                .map(p -> new PaymentSummary(p.getId(), p.getProvider(), p.getProviderPaymentId(), p.getAmount(),
                        p.getStatus().name(), p.getMethod(), p.getFailureReason(), p.getCreatedAt(),
                        p.getCapturedAt()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<RefundSummary> refunds(UUID orderId) {
        return refunds.findByOrderIdOrderByCreatedAtAsc(orderId).stream()
                .map(r -> new RefundSummary(r.getId(), r.getRefundNumber(), r.getType().name(), r.getAmount(),
                        r.getStatus().name(), r.getReason(), r.getCreatedAt(), r.getCompletedAt()))
                .toList();
    }
}
