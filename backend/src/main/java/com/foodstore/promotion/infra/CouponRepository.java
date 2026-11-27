package com.foodstore.promotion.infra;

import com.foodstore.promotion.domain.Coupon;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface CouponRepository extends JpaRepository<Coupon, UUID> {

    /** {@code code} is citext, so the lookup is case-insensitive; callers pass it upper-cased as well. */
    Optional<Coupon> findByCode(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Coupon c where c.code = :code")
    Optional<Coupon> findByCodeForUpdate(String code);

    boolean existsByCode(String code);

    /**
     * Takes one use of the coupon if the total limit allows it. The UPDATE row-locks the coupon until the
     * transaction ends, so concurrent checkouts can't both take the last use. Returns 1 on success.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE coupons SET used_count = used_count + 1, updated_at = now()
            WHERE id = :id AND (usage_limit_total IS NULL OR used_count < usage_limit_total)
            """, nativeQuery = true)
    int takeUse(UUID id);

    @Modifying(flushAutomatically = true)
    @Query(value = "UPDATE coupons SET used_count = used_count + 1, updated_at = now() WHERE id = :id",
            nativeQuery = true)
    int forceTakeUse(UUID id);

    @Modifying(flushAutomatically = true)
    @Query(value = "UPDATE coupons SET used_count = greatest(used_count - 1, 0), updated_at = now() WHERE id = :id",
            nativeQuery = true)
    int giveBackUse(UUID id);

    /** Current counter straight from the database (the entity may be stale after {@link #takeUse}). */
    @Query(value = "SELECT used_count FROM coupons WHERE id = :id", nativeQuery = true)
    int usedCount(UUID id);

    @Query("""
            select c from Coupon c
            where (:q is null or lower(c.code) like lower(concat('%', cast(:q as string), '%'))
                   or lower(c.description) like lower(concat('%', cast(:q as string), '%')))
              and (:status is null or c.status = :status)
            """)
    Page<Coupon> search(String q, Coupon.Status status, Pageable pageable);
}
