package com.foodstore.inventory.infra;

import com.foodstore.inventory.domain.StockReservation;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StockReservationRepository extends JpaRepository<StockReservation, UUID> {

    List<StockReservation> findByOrderIdAndStatus(UUID orderId, StockReservation.Status status);

    List<StockReservation> findByOrderIdOrderByCreatedAtAsc(UUID orderId);
}
