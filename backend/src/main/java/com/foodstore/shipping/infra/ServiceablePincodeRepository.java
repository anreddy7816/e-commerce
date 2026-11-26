package com.foodstore.shipping.infra;

import com.foodstore.shipping.domain.ServiceablePincode;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ServiceablePincodeRepository extends JpaRepository<ServiceablePincode, String> {

    @Query("""
            select p from ServiceablePincode p
            where (:q is null or p.pincode like concat(cast(:q as string), '%')
                   or lower(p.city) like lower(concat('%', cast(:q as string), '%')))
            """)
    Page<ServiceablePincode> search(String q, Pageable pageable);
}
