package com.foodstore.payment.infra;

import com.foodstore.payment.domain.Refund;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface RefundRepository extends JpaRepository<Refund, UUID> {

    List<Refund> findByOrderIdOrderByCreatedAtAsc(UUID orderId);

    boolean existsByPaymentId(UUID paymentId);

    @Query("select r from Refund r where (:status is null or r.status = :status)")
    Page<Refund> search(Refund.Status status, Pageable pageable);

    /** Completed refunds that reduce what the customer paid for the order (duplicate-payment refunds don't). */
    @Query("""
            select coalesce(sum(r.amount), 0) from Refund r
            where r.orderId = :orderId
              and r.status = com.foodstore.payment.domain.Refund.Status.COMPLETED
              and r.type <> com.foodstore.payment.domain.Refund.Type.DUPLICATE_PAYMENT
            """)
    BigDecimal completedForOrder(UUID orderId);
}
