package com.foodstore.payment.infra;

import com.foodstore.payment.domain.Payment;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    /** All attempts on one provider order, locked, so concurrent webhook + verify calls serialise. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.provider = :provider and p.providerOrderId = :providerOrderId order by p.id")
    List<Payment> lockByProviderOrder(String provider, String providerOrderId);

    List<Payment> findByOrderIdOrderByCreatedAtAsc(UUID orderId);

    Optional<Payment> findFirstByOrderIdAndProviderAndProviderOrderId(UUID orderId, String provider,
                                                                      String providerOrderId);

    /** The newest provider order of an order (reused for retries so one order isn't paid twice). */
    Optional<Payment> findFirstByOrderIdAndProviderOrderByCreatedAtDesc(UUID orderId, String provider);

    @Query("select distinct p.providerOrderId from Payment p where p.orderId = :orderId and p.provider = :provider")
    List<String> providerOrderIds(UUID orderId, String provider);
}
