package com.foodstore.customer.infra;

import com.foodstore.customer.domain.Address;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AddressRepository extends JpaRepository<Address, UUID> {

    /** Ownership is part of every lookup: another user's address is simply "not found". */
    Optional<Address> findByIdAndUserIdAndArchivedAtIsNull(UUID id, UUID userId);

    List<Address> findByUserIdAndArchivedAtIsNullOrderByIsDefaultDescCreatedAtAsc(UUID userId);

    long countByUserIdAndArchivedAtIsNull(UUID userId);

    @Modifying(flushAutomatically = true)
    @Query("update Address a set a.isDefault = false where a.userId = :userId and a.isDefault = true")
    int clearDefault(UUID userId);
}
