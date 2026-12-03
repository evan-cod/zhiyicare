package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;

import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 错误码到 HTTP 状态与可重试标记的映射必须稳定，前端依赖它决定是否展示重试。 */
class ErrorCodeTest {

    @Test
    @DisplayName("状态码映射")
    void statusMapping() {
        assertThat(ErrorCode.AUTH_REQUIRED.httpStatus()).isEqualTo(401);
        assertThat(ErrorCode.FORBIDDEN.httpStatus()).isEqualTo(403);
        assertThat(ErrorCode.NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(ErrorCode.VERSION_CONFLICT.httpStatus()).isEqualTo(409);
        assertThat(ErrorCode.BUSINESS_RULE_VIOLATION.httpStatus()).isEqualTo(422);
        assertThat(ErrorCode.SERVICE_UNAVAILABLE.httpStatus()).isEqualTo(503);
    }

    @Test
    @DisplayName("只有依赖与资源竞争类错误标记为可重试")
    void retryableOnlyForTransientFailures() {
        assertThat(ErrorCode.TASK_CREATE_BUSY.retryable()).isTrue();
        assertThat(ErrorCode.SERVICE_UNAVAILABLE.retryable()).isTrue();
        assertThat(ErrorCode.VALIDATION_FAILED.retryable()).isFalse();
        assertThat(ErrorCode.FORBIDDEN.retryable()).isFalse();
        assertThat(ErrorCode.BUSINESS_RULE_VIOLATION.retryable()).isFalse();
    }
}
