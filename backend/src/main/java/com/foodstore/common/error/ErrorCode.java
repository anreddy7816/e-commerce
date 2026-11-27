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
    UNSUPPORTED_IMAGE(HttpStatus.BAD_REQUEST, "Unsupported image"),
    FILE_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "File too large"),
    SLUG_ALREADY_EXISTS(HttpStatus.CONFLICT, "Slug already in use"),
    SKU_ALREADY_EXISTS(HttpStatus.CONFLICT, "SKU already in use"),
    BATCH_ALREADY_EXISTS(HttpStatus.CONFLICT, "Batch code already exists for this variant"),
    CATEGORY_IN_USE(HttpStatus.CONFLICT, "Category is in use"),
    INVALID_CATEGORY_PARENT(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid parent category"),
    PRODUCT_NOT_PUBLISHABLE(HttpStatus.UNPROCESSABLE_ENTITY, "Product is not ready to publish"),
    INVALID_STATE_TRANSITION(HttpStatus.CONFLICT, "Invalid state transition"),
    INSUFFICIENT_STOCK(HttpStatus.CONFLICT, "Insufficient stock"),
    INVALID_BATCH(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid batch"),
    OUT_OF_STOCK(HttpStatus.CONFLICT, "Out of stock"),
    PRODUCT_UNAVAILABLE(HttpStatus.CONFLICT, "Product unavailable"),
    PINCODE_NOT_SERVICEABLE(HttpStatus.UNPROCESSABLE_ENTITY, "We don't deliver to this PIN code yet"),
    COD_NOT_AVAILABLE(HttpStatus.UNPROCESSABLE_ENTITY, "Cash on delivery not available"),
    COUPON_INVALID(HttpStatus.UNPROCESSABLE_ENTITY, "Coupon can't be applied"),
    COUPON_CODE_EXISTS(HttpStatus.CONFLICT, "Coupon code already exists"),
    EMAIL_ALREADY_REGISTERED(HttpStatus.CONFLICT, "Email already registered"),
    PHONE_ALREADY_REGISTERED(HttpStatus.CONFLICT, "Phone already registered"),
    CONCURRENT_MODIFICATION(HttpStatus.CONFLICT, "Resource was modified by someone else"),
    LIMIT_EXCEEDED(HttpStatus.UNPROCESSABLE_ENTITY, "Limit exceeded"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Too many requests"),
    IDEMPOTENCY_KEY_REQUIRED(HttpStatus.BAD_REQUEST, "Idempotency-Key header required"),
    IDEMPOTENCY_KEY_REUSED(HttpStatus.UNPROCESSABLE_ENTITY, "Idempotency key already used for a different request"),
    ORDER_NOT_CANCELLABLE(HttpStatus.CONFLICT, "Order can no longer be cancelled"),
    ORDER_NOT_PAYABLE(HttpStatus.CONFLICT, "Order can't be paid"),
    PAYMENT_VERIFICATION_FAILED(HttpStatus.BAD_REQUEST, "Payment could not be verified"),
    INVALID_WEBHOOK_SIGNATURE(HttpStatus.BAD_REQUEST, "Invalid webhook signature"),
    PAYMENT_PROVIDER_ERROR(HttpStatus.BAD_GATEWAY, "Payment provider unavailable"),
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
