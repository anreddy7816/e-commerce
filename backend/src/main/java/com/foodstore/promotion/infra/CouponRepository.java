package com.foodstore.promotion.infra;

import com.foodstore.promotion.domain.Coupon;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface CouponRepository extends JpaRepository<Coupon, UUID> {

    /** {@code code} is citext, so the lookup is case-insensitive; callers pass it upper-cased as well. */
    Optional<Coupon> findByCode(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Coupon c where c.code = :code")
    Optional<Coupon> findByCodeForUpdate(String code);

    boolean existsByCode(String code);

    @Query("""
            select c from Coupon c
            where (:q is null or lower(c.code) like lower(concat('%', cast(:q as string), '%'))
                   or lower(c.description) like lower(concat('%', cast(:q as string), '%')))
              and (:status is null or c.status = :status)
            """)
    Page<Coupon> search(String q, Coupon.Status status, Pageable pageable);
}
