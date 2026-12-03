package com.hexiao.zhiyiyunhu.shared;

/** 稳定错误码，对应 contracts/common/README.md 的建议编码。 */
public enum ErrorCode {
    VALIDATION_FAILED(400),
    AUTH_REQUIRED(401),
    AUTH_INVALID_CREDENTIALS(401),
    FORBIDDEN(403),
    NOT_FOUND(404),
    VERSION_CONFLICT(409),
    IDEMPOTENCY_CONFLICT(409),
    CONFLICT(409),
    TASK_CREATE_BUSY(409),
    BED_OCCUPIED(409),
    PAYLOAD_TOO_LARGE(413),
    UNSUPPORTED_MEDIA_TYPE(415),
    BUSINESS_RULE_VIOLATION(422),
    RATE_LIMITED(429),
    UPSTREAM_FAILURE(502),
    SERVICE_UNAVAILABLE(503),
    INTERNAL_ERROR(500);

    private final int httpStatus;

    ErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public boolean retryable() {
        return this == TASK_CREATE_BUSY || this == RATE_LIMITED
                || this == UPSTREAM_FAILURE || this == SERVICE_UNAVAILABLE;
    }
}
