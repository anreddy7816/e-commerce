package com.foodstore.common.security;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import static org.assertj.core.api.Assertions.assertThat;

class AuthoritiesMappingTest {

    private static Set<String> authorities(String audience, String... roles) {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "RS256").subject("u")
                .audience(List.of(audience)).claim(JwtClaims.ROLES, List.of(roles))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        return SecurityConfig.authorities(jwt).stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
    }

    @Test
    void customerGetsNoPermissionsAndNoStaffRole() {
        assertThat(authorities("customer", "CUSTOMER")).containsExactly("ROLE_CUSTOMER");
    }

    @Test
    void adminGetsAllPermissionsAndStaffRoleOnlyWithAdminAudience() {
        Set<String> admin = authorities("admin", "ADMIN");
        assertThat(admin).contains("ROLE_ADMIN", "ROLE_STAFF", "PERM_CATALOG", "PERM_USERS", "PERM_REFUNDS");
        assertThat(authorities("customer", "ADMIN")).doesNotContain("ROLE_STAFF");
    }

    @Test
    void supportCanReadOrdersButNotManageCatalog() {
        Set<String> support = authorities("admin", "SUPPORT");
        assertThat(support).contains("PERM_SUPPORT", "PERM_ORDERS_READ", "ROLE_STAFF");
        assertThat(support).doesNotContain("PERM_CATALOG", "PERM_ORDERS", "PERM_REFUNDS");
    }

    @Test
    void unknownRolesAreIgnored() {
        assertThat(authorities("admin", "SUPERUSER")).isEmpty();
    }
}
