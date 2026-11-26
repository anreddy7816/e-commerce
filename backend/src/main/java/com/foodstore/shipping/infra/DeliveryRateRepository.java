package com.foodstore.shipping.infra;

import com.foodstore.shipping.domain.DeliveryRate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeliveryRateRepository extends JpaRepository<DeliveryRate, UUID> {

    List<DeliveryRate> findByZoneOrderByMinOrderValueDesc(String zone);

    List<DeliveryRate> findAllByOrderByZoneAscMinOrderValueAsc();
}
