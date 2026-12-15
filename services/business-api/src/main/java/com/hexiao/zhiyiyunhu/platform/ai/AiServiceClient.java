package com.hexiao.zhiyiyunhu.platform.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Java → Python 的 JSON 调用。仅在内部网络使用，附带服务身份头。 */
@Component
public class AiServiceClient {

    private final AiServiceProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient http;

    public AiServiceClient(AiServiceProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)  // uvicorn 不支持 h2c 升级，必须降级到 HTTP/1.1
                .connectTimeout(Duration.ofMillis(properties.connectTimeoutMs()))
                .build();
    }

    public JsonNode post(String path, Object body) {
        return send(build(path, body));
    }

    public JsonNode get(String path) {
        return get(path, Map.of());
    }

    public JsonNode get(String path, Map<String, String> query) {
        String suffix = query.entrySet().stream()
                .map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
                .collect(Collectors.joining("&"));
        String uri = properties.baseUrl() + path + (suffix.isEmpty() ? "" : "?" + suffix);
        return send(HttpRequest.newBuilder()
                .uri(URI.create(uri))
                .timeout(Duration.ofMillis(properties.readTimeoutMs()))
                .header("X-Service-Token", properties.serviceToken())
                .GET()
                .build());
    }

    public static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private HttpRequest build(String path, Object body) {
        try {
            String json = body == null ? "{}" : objectMapper.writeValueAsString(body);
            return HttpRequest.newBuilder()
                    .uri(URI.create(properties.baseUrl() + path))
                    .timeout(Duration.ofMillis(properties.readTimeoutMs()))
                    .header("Content-Type", "application/json")
                    .header("X-Service-Token", properties.serviceToken())
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();
        } catch (IOException e) {
            throw new IllegalStateException("序列化内部请求失败", e);
        }
    }

    private JsonNode send(HttpRequest request) {
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 500) {
                throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "AI 服务暂不可用");
            }
            JsonNode node = objectMapper.readTree(response.body());
            if (response.statusCode() >= 400) {
                String message = node.path("detail").isTextual()
                        ? node.path("detail").asText()
                        : node.path("message").asText("AI 服务拒绝了请求");
                message = message.length() > 200 ? message.substring(0, 200) : message;
                ErrorCode code = switch (response.statusCode()) {
                    case 400 -> ErrorCode.VALIDATION_FAILED;
                    case 403 -> ErrorCode.FORBIDDEN;
                    case 404 -> ErrorCode.NOT_FOUND;
                    case 409 -> ErrorCode.IDEMPOTENCY_CONFLICT;
                    case 422 -> ErrorCode.BUSINESS_RULE_VIOLATION;
                    case 429 -> ErrorCode.RATE_LIMITED;
                    default -> ErrorCode.UPSTREAM_FAILURE;
                };
                throw new BusinessException(code, message);
            }
            return node;
        } catch (java.net.http.HttpTimeoutException e) {
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "AI 服务响应超时");
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "无法连接 AI 服务，请稍后重试");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "AI 调用被中断");
        }
    }
}
