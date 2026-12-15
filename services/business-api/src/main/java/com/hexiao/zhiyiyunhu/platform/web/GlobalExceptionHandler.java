package com.hexiao.zhiyiyunhu.platform.web;

import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import com.hexiao.zhiyiyunhu.shared.RequestId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** 统一错误契约：{error:{code,message,details,retryable},requestId}，不返回堆栈或 SQL。 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Map<String, Object>> handleBusiness(BusinessException ex) {
        return build(ex.code(), ex.getMessage(), ex.details());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, Object> details = new LinkedHashMap<>();
        Map<String, String> fields = ex.getBindingResult().getFieldErrors().stream()
                .collect(Collectors.toMap(FieldError::getField, f -> f.getDefaultMessage() == null ? "invalid" : f.getDefaultMessage(), (a, b) -> a));
        details.put("fields", fields);
        return build(ErrorCode.VALIDATION_FAILED, "参数校验失败", details);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class, IllegalArgumentException.class})
    public ResponseEntity<Map<String, Object>> handleBadRequest(Exception ex) {
        return build(ErrorCode.VALIDATION_FAILED, "请求格式不正确", null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(NoResourceFoundException ex) {
        return build(ErrorCode.NOT_FOUND, "资源不存在", null);
    }

    /** Redis/会话存储不可用：明确返回 503，不把依赖故障伪装成业务错误。 */
    @ExceptionHandler({org.springframework.data.redis.RedisConnectionFailureException.class,
            org.springframework.data.redis.RedisSystemException.class,
            io.lettuce.core.RedisCommandTimeoutException.class,
            org.springframework.dao.DataAccessResourceFailureException.class})
    public ResponseEntity<Map<String, Object>> handleRedisDown(Exception ex) {
        log.warn("会话或缓存依赖不可用 requestId={} type={}", RequestId.current(), ex.getClass().getSimpleName());
        return build(ErrorCode.SERVICE_UNAVAILABLE, "依赖服务暂不可用，请稍后重试", null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnexpected(Exception ex) {
        log.error("未处理异常 requestId={}", RequestId.current(), ex);
        return build(ErrorCode.INTERNAL_ERROR, "服务内部错误", null);
    }

    private ResponseEntity<Map<String, Object>> build(ErrorCode code, String message, Map<String, Object> details) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code.name());
        error.put("message", message);
        if (details != null && !details.isEmpty()) {
            error.put("details", details);
        }
        error.put("retryable", code.retryable());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", error);
        body.put("requestId", RequestId.current());
        ResponseEntity.BodyBuilder response = ResponseEntity.status(code.httpStatus());
        if (code == ErrorCode.RATE_LIMITED && details != null
                && details.get("retryAfterSeconds") instanceof Number seconds
                && seconds.longValue() > 0) {
            response.header("Retry-After", String.valueOf(seconds.longValue()));
        }
        return response.body(body);
    }
}
