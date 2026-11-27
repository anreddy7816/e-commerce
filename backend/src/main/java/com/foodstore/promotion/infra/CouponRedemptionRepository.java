package com.foodstore.promotion.infra;

import com.foodstore.promotion.domain.CouponRedemption;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CouponRedemptionRepository extends JpaRepository<CouponRedemption, UUID> {

    /** Uses that count towards limits: reserved (order pending) or confirmed. Matches by account or phone. */
    @Query("""
            select count(r) from CouponRedemption r
            where r.couponId = :couponId
              and r.status <> com.foodstore.promotion.domain.CouponRedemption.Status.RELEASED
              and ((:userId is not null and r.userId = :userId) or (:phone is not null and r.phone = :phone))
            """)
    long countActiveUses(UUID couponId, UUID userId, String phone);

    Optional<CouponRedemption> findByOrderId(UUID orderId);
}
