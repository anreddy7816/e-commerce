package com.foodstore.payment.application;

import com.foodstore.common.audit.AuditService;
import com.foodstore.common.error.ApiException;
import com.foodstore.common.security.CurrentUser;
import com.foodstore.common.web.PageResponse;
import com.foodstore.order.application.OrderService;
import com.foodstore.payment.domain.Refund;
import com.foodstore.payment.infra.RefundRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Refund records: created automatically, completed manually by an admin in M4. */
@Service
public class RefundService {

    private final RefundRepository refunds;
    private final OrderService orders;
    private final AuditService audit;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public RefundService(RefundRepository refunds, OrderService orders, AuditService audit, JdbcTemplate jdbc,
                         Clock clock) {
        this.refunds = refunds;
        this.orders = orders;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record RefundView(UUID id, String refundNumber, UUID orderId, UUID paymentId, String type,
                             BigDecimal amount, String currency, String reason, String status,
                             String manualReference, Instant createdAt, Instant completedAt) {
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Refund createApproved(UUID orderId, UUID paymentId, Refund.Type type, BigDecimal amount, String reason) {
        Refund r = Refund.approved(nextNumber(), orderId, paymentId, type, amount, reason, CurrentUser.idOrNull());
        refunds.save(r);
        audit.recordAs(CurrentUser.idOrNull(), CurrentUser.idOrNull() == null ? "SYSTEM" : CurrentUser.primaryRoleOrNull(),
                "REFUND_CREATED", "REFUND", r.getId(), null, r.auditSnapshot());
        return r;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean existsForPayment(UUID paymentId) {
        return refunds.existsByPaymentId(paymentId);
    }

    @Transactional(readOnly = true)
    public PageResponse<RefundView> list(Refund.Status status, int page, int size) {
        return PageResponse.of(refunds.search(status, PageRequest.of(page, size,
                Sort.by(Sort.Direction.DESC, "createdAt"))), RefundService::view);
    }

    /**
     * Records that the money was sent back (bank/UPI transfer or a refund made in the Razorpay dashboard) and
     * updates the order's payment status.
     */
    @Transactional
    public RefundView markCompleted(UUID refundId, String reference) {
        Refund r = refunds.findById(refundId).orElseThrow(ApiException::notFound);
        Map<String, Object> before = r.auditSnapshot();
        r.completeManually(reference.strip(), CurrentUser.idOrNull(), clock.instant());
        refunds.flush();
        audit.record("REFUND_COMPLETED", "REFUND", refundId, before, r.auditSnapshot());
        orders.onRefundsCompleted(r.getOrderId(), refunds.completedForOrder(r.getOrderId()));
        return view(r);
    }

    static RefundView view(Refund r) {
        return new RefundView(r.getId(), r.getRefundNumber(), r.getOrderId(), r.getPaymentId(), r.getType().name(),
                r.getAmount(), "INR", r.getReason(), r.getStatus().name(), r.getManualReference(), r.getCreatedAt(),
                r.getCompletedAt());
    }

    private String nextNumber() {
        Long n = jdbc.queryForObject("SELECT nextval('refund_number_seq')", Long.class);
        return "RF-" + clock.instant().atZone(ZoneId.of("Asia/Kolkata")).getYear() + "-" + String.format("%06d", n);
    }
}
