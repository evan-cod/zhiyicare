package com.hexiao.zhiyiyunhu.platform.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.shared.RequestId;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 最外层异常兜底。
 * 过滤器链内（如会话存储失效）抛出的异常不会进入 ControllerAdvice，
 * 这里统一转换为 JSON 错误体，并明确区分 503 依赖不可用。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ErrorJsonFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(ErrorJsonFilter.class);

    private final ObjectMapper objectMapper;

    public ErrorJsonFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        } catch (Exception ex) {
            if (response.isCommitted()) {
                log.warn("响应已提交后发生异常，无法改写 body requestId={}", RequestId.current());
                return;
            }
            boolean dependencyDown = isDependencyFailure(ex);
            log.warn("请求处理失败 requestId={} type={} dependencyDown={}",
                    RequestId.current(), ex.getClass().getSimpleName(), dependencyDown);
            writeError(response, dependencyDown);
        }
    }

    /** 沿 cause 链判断是否为 Redis/Lettuce 依赖故障，识别类名而不强绑定具体异常类型。 */
    private boolean isDependencyFailure(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            String name = t.getClass().getName();
            if (name.contains("lettuce") || name.contains("Redis")
                    || t instanceof org.springframework.dao.DataAccessResourceFailureException) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    private void writeError(HttpServletResponse response, boolean dependencyDown) throws IOException {
        int status = dependencyDown ? 503 : 500;
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", dependencyDown ? "SERVICE_UNAVAILABLE" : "INTERNAL_ERROR");
        error.put("message", dependencyDown ? "依赖服务暂不可用，请稍后重试" : "服务内部错误");
        error.put("retryable", dependencyDown);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", error);
        body.put("requestId", RequestId.current());
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        objectMapper.writeValue(response.getOutputStream(), body);
    }
}
