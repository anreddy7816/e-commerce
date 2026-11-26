package com.foodstore.auth.domain;

public enum UserStatus {
    ACTIVE,
    /** Locked by an administrator (temporary lockouts use {@code locked_until} instead). */
    LOCKED,
    DISABLED
}
