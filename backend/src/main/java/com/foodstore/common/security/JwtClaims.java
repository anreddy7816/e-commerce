package com.foodstore.common.security;

/** Claim names and audience values shared by token issuing and validation. */
public final class JwtClaims {

    public static final String ROLES = "roles";
    public static final String AUD_CUSTOMER = "customer";
    public static final String AUD_ADMIN = "admin";

    private JwtClaims() {
    }
}
