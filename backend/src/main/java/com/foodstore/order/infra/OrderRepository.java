package com.foodstore.order.infra;

import com.foodstore.order.domain.Order;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    /** Every state change starts by locking the order row; this must be the first load of it in the transaction. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findByIdForUpdate(UUID id);

    Page<Order> findByUserId(UUID userId, Pageable pageable);

    Optional<Order> findByIdAndUserId(UUID id, UUID userId);

    @Query("""
            select o.id from Order o
            where o.status = com.foodstore.order.domain.Order.Status.PENDING_PAYMENT and o.paymentDueAt < :now
            order by o.paymentDueAt
            """)
    List<UUID> findOverduePendingIds(Instant now, Pageable limit);

    @Query("""
            select o.id from Order o
            where o.status = com.foodstore.order.domain.Order.Status.PENDING_PAYMENT and o.placedAt < :placedBefore
            order by o.placedAt
            """)
    List<UUID> findPendingPlacedBefore(Instant placedBefore, Pageable limit);

    /** Orders that count as "placed" for first-order coupons: anything not cancelled. */
    @Query("""
            select count(o) from Order o
            where o.status <> com.foodstore.order.domain.Order.Status.CANCELLED
              and ((:userId is not null and o.userId = :userId) or (:phone is not null and o.contactPhone = :phone))
            """)
    long countPlaced(UUID userId, String phone);

    @Query("""
            select o from Order o
            where (:status is null or o.status = :status)
              and (:paymentStatus is null or o.paymentStatus = :paymentStatus)
              and (:method is null or o.paymentMethod = :method)
              and (:fulfillment is null or o.fulfillmentStatus = :fulfillment)
              and o.placedAt >= :from and o.placedAt < :to
              and (cast(:q as string) is null or o.orderNumber = cast(:q as string)
                   or o.contactPhone = cast(:q as string) or lower(o.contactEmail) = lower(cast(:q as string)))
            """)
    Page<Order> search(Order.Status status, Order.PaymentStatus paymentStatus, Order.PaymentMethod method,
                       Order.FulfillmentStatus fulfillment, Instant from, Instant to, String q, Pageable pageable);
}
