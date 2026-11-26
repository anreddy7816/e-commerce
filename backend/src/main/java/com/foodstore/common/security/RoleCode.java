package com.foodstore.common.security;

import java.util.EnumSet;
import java.util.Set;

/** Roles stored in the {@code roles} table, and the permissions each one grants. */
public enum RoleCode {
    CUSTOMER(EnumSet.noneOf(Permission.class)),
    ADMIN(EnumSet.allOf(Permission.class)),
    CATALOG_MANAGER(EnumSet.of(Permission.CATALOG, Permission.INVENTORY)),
    ORDER_MANAGER(EnumSet.of(Permission.ORDERS, Permission.REFUNDS, Permission.INVENTORY_READ)),
    SUPPORT(EnumSet.of(Permission.SUPPORT, Permission.ORDERS_READ));

    private final Set<Permission> permissions;

    RoleCode(Set<Permission> permissions) {
        this.permissions = permissions;
    }

    public Set<Permission> permissions() {
        return permissions;
    }

    /** True for roles that may sign in to the admin portal. */
    public boolean isStaff() {
        return this != CUSTOMER;
    }
}
