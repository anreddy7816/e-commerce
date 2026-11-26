package com.foodstore.common.error;

import org.springframework.http.HttpStatus;

/**
 * Stable machine-readable error codes. Frontends switch on {@link #name()}, never on message text.
 */
public enum ErrorCode {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Validation failed"),
    MALFORMED_REQUEST(HttpStatus.BAD_REQUEST, "Malformed request"),
    WEAK_PASSWORD(HttpStatus.BAD_REQUEST, "Password does not meet requirements"),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "Authentication required"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Invalid credentials"),
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "Session expired"),
    INVALID_OTP(HttpStatus.UNAUTHORIZED, "Invalid or expired OTP"),
    ACCOUNT_LOCKED(HttpStatus.LOCKED, "Account temporarily locked"),
    ACCOUNT_DISABLED(HttpStatus.FORBIDDEN, "Account disabled"),
    ACCESS_DENIED(HttpStatus.FORBIDDEN, "Access denied"),
    CSRF_INVALID(HttpStatus.FORBIDDEN, "Missing or invalid CSRF token"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "Resource not found"),
    EMAIL_ALREADY_REGISTERED(HttpStatus.CONFLICT, "Email already registered"),
    PHONE_ALREADY_REGISTERED(HttpStatus.CONFLICT, "Phone already registered"),
    CONCURRENT_MODIFICATION(HttpStatus.CONFLICT, "Resource was modified by someone else"),
    LIMIT_EXCEEDED(HttpStatus.UNPROCESSABLE_ENTITY, "Limit exceeded"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Too many requests"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error");

    private final HttpStatus status;
    private final String title;

    ErrorCode(HttpStatus status, String title) {
        this.status = status;
        this.title = title;
    }

    public HttpStatus status() {
        return status;
    }

    public String title() {
        return title;
    }

    public String typeUri() {
        return "https://errors.foodstore.local/" + name().toLowerCase().replace('_', '-');
    }
}
