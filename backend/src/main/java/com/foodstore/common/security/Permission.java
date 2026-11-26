package com.foodstore.common.security;

/**
 * Fine-grained admin permissions. Exposed to Spring Security as authorities {@code PERM_<NAME>}, used as
 * {@code @PreAuthorize("hasAuthority('PERM_CATALOG')")}.
 */
public enum Permission {
    CATALOG,
    INVENTORY,
    INVENTORY_READ,
    ORDERS,
    ORDERS_READ,
    REFUNDS,
    SUPPORT,
    MARKETING,
    REPORTS,
    SETTINGS,
    USERS;

    public String authority() {
        return "PERM_" + name();
    }
}
