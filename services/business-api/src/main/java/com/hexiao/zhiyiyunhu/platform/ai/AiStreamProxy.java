package com.hexiao.zhiyiyunhu.platform.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * SSE 转发。
 *
 * 逐帧读取上游事件并原样转发，不缓冲整段回答；浏览器断开时停止读取上游。
 * 上游异常会下发一条 error 事件，不让前端面对静默中断。
 */
@Component
public class AiStreamProxy {

    private static final Logger log = LoggerFactory.getLogger(AiStreamProxy.class);

    private final AiServiceProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient http;

    public AiStreamProxy(AiServiceProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)  // uvicorn 不支持 h2c 升级，必须降级到 HTTP/1.1
                .connectTimeout(Duration.ofMillis(properties.connectTimeoutMs()))
                .build();
    }

    /** 在独立线程转发，不占用请求线程。 */
    public void proxy(String path, Object body, SseEmitter emitter, Runnable onDone) {
        Thread worker = new Thread(() -> doProxy(path, body, emitter, onDone), "ai-sse-proxy");
        worker.setDaemon(true);
        emitter.onTimeout(worker::interrupt);
        emitter.onError(error -> worker.interrupt());
        worker.start();
    }

    private void doProxy(String path, Object body, SseEmitter emitter, Runnable onDone) {
        HttpRequest request;
        Frame frame = new Frame();
        try {
            request = HttpRequest.newBuilder()
                    .uri(URI.create(properties.baseUrl() + path))
                    .timeout(Duration.ofMillis(properties.readTimeoutMs()))
                    .header("Content-Type", "application/json")
                    .header("Accept", "text/event-stream")
                    .header("X-Service-Token", properties.serviceToken())
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                    .build();
        } catch (IOException e) {
            fail(emitter, "UPSTREAM_FAILURE", "无法构造请求");
            return;
        }

        try {
            HttpResponse<Stream<String>> response = http.send(request, HttpResponse.BodyHandlers.ofLines());
            try (Stream<String> lines = response.body()) {
                if (response.statusCode() >= 400) {
                    String detail = lines.reduce("", (a, b) -> a + b);
                    fail(emitter, response.statusCode() == 409 ? "CONVERSATION_BUSY" : "UPSTREAM_FAILURE",
                            extractMessage(detail));
                    return;
                }
                var iterator = lines.iterator();
                while (iterator.hasNext()) {
                    frame.accept(iterator.next(), emitter);
                }
                frame.flush(emitter);
            }
            emitter.complete();
        } catch (ClientGone e) {
            log.debug("浏览器已断开，停止读取上游");
        } catch (IOException | UncheckedIOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            fail(emitter, "UPSTREAM_FAILURE", "AI 服务连接中断");
        } finally {
            if (frame.completed) {
                onDone.run();
            }
        }
    }

    /** SSE 帧累积：event 名与 data 行配对后再推送，保留事件语义。 */
    private static final class Frame {
        private final StringBuilder data = new StringBuilder();
        private String event = "message";
        private boolean completed;

        void accept(String line, SseEmitter emitter) {
            if (line == null) {
                return;
            }
            if (line.isEmpty()) {
                flush(emitter);
                return;
            }
            if (line.startsWith(":")) {
                send(emitter, null, line.substring(1).trim());
                return;
            }
            if (line.startsWith("event:")) {
                event = line.substring(6).trim();
                return;
            }
            if (line.startsWith("data:")) {
                if (data.length() > 0) {
                    data.append('\n');
                }
                data.append(line.substring(5).trim());
            }
        }

        void flush(SseEmitter emitter) {
            if (data.length() == 0 && "message".equals(event)) {
                return;
            }
            completed |= "done".equals(event);
            send(emitter, event, data.toString());
            data.setLength(0);
            event = "message";
        }

        private void send(SseEmitter emitter, String name, String payload) {
            try {
                emitter.send(name == null
                        ? SseEmitter.event().comment(payload)
                        : SseEmitter.event().name(name).data(payload));
            } catch (Exception e) {
                throw new ClientGone(e);
            }
        }
    }

    private String extractMessage(String body) {
        try {
            JsonNode node = objectMapper.readTree(body);
            return node.path("detail").asText("AI 服务拒绝了请求");
        } catch (Exception e) {
            return "AI 服务拒绝了请求";
        }
    }

    private void fail(SseEmitter emitter, String code, String message) {
        try {
            emitter.send(SseEmitter.event().name("error")
                    .data(objectMapper.writeValueAsString(
                            Map.of("code", code, "message", message, "retryable", true))));
        } catch (Exception ignored) {
            // 连接已断开
        } finally {
            emitter.complete();
        }
    }

    static class ClientGone extends RuntimeException {
        ClientGone(Throwable cause) {
            super(cause);
        }
    }
}
