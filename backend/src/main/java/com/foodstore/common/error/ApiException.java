package com.foodstore.common.error;

import java.util.Map;

/**
 * Business error that maps to an RFC 9457 Problem Details response. Optional {@code properties} are added
 * to the body as extra members (e.g. {@code "items": [{"variantId": …, "available": 2}]}).
 */
public class ApiException extends RuntimeException {

    private final ErrorCode code;
    private final Long retryAfterSeconds;
    private final Map<String, Object> properties;

    public ApiException(ErrorCode code) {
        this(code, code.title(), null, Map.of());
    }

    public ApiException(ErrorCode code, String detail) {
        this(code, detail, null, Map.of());
    }

    public ApiException(ErrorCode code, String detail, Long retryAfterSeconds) {
        this(code, detail, retryAfterSeconds, Map.of());
    }

    public ApiException(ErrorCode code, String detail, Map<String, Object> properties) {
        this(code, detail, null, properties);
    }

    private ApiException(ErrorCode code, String detail, Long retryAfterSeconds, Map<String, Object> properties) {
        super(detail);
        this.code = code;
        this.retryAfterSeconds = retryAfterSeconds;
        this.properties = properties == null ? Map.of() : Map.copyOf(properties);
    }

    public static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND);
    }

    public ErrorCode code() {
        return code;
    }

    public Long retryAfterSeconds() {
        return retryAfterSeconds;
    }

    public Map<String, Object> properties() {
        return properties;
    }
}
