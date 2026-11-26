package com.foodstore.auth.infra;

import com.foodstore.auth.domain.Role;
import com.foodstore.common.security.RoleCode;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RoleRepository extends JpaRepository<Role, UUID> {

    Optional<Role> findByCode(RoleCode code);
}
