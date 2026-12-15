package com.hexiao.zhiyiyunhu.platform.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.platform.ai.AiServiceProperties;
import com.hexiao.zhiyiyunhu.shared.RequestId;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** 内部服务身份只证明调用方是 AI 服务，业务对象授权仍由各模块单独校验。 */
@Component
public class ServiceTokenFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Service-Token";

    private final AiServiceProperties properties;
    private final ObjectMapper objectMapper;

    public ServiceTokenFilter(AiServiceProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !path.startsWith("/internal/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String expected = properties.serviceToken();
        String actual = request.getHeader(HEADER);
        if (expected == null || expected.isBlank() || actual == null || !matches(expected, actual)) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            Map<String, Object> error = new LinkedHashMap<>();
            error.put("code", "SERVICE_UNAUTHORIZED");
            error.put("message", "内部服务身份校验失败");
            error.put("retryable", false);
            objectMapper.writeValue(response.getOutputStream(), Map.of(
                    "error", error,
                    "requestId", RequestId.current()));
            return;
        }
        filterChain.doFilter(request, response);
    }

    private boolean matches(String expected, String actual) {
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }
}
