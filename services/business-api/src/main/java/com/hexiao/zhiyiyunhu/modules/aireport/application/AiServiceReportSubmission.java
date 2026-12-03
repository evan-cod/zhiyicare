package com.hexiao.zhiyiyunhu.modules.aireport.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi;
import com.hexiao.zhiyiyunhu.platform.ai.AiServiceClient;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * 真实实现：把报告提交给 Python 分析服务。
 *
 * 文本类附件在提交时读取内容一并携带；PDF/图片只传 fileId，由 AI 服务回调取原文
 * （当前 OCR 未实现，会得到 NEEDS_INPUT 而不是编造内容）。
 */
@Component
@Primary
public class AiServiceReportSubmission implements ReportSubmissionPort {

    private static final Logger log = LoggerFactory.getLogger(AiServiceReportSubmission.class);
    private static final int MAX_INLINE_CHARS = 12000;

    private final AiServiceClient client;
    private final FileAccessApi fileAccessApi;
    private final ObjectMapper objectMapper;

    public AiServiceReportSubmission(AiServiceClient client, FileAccessApi fileAccessApi,
                                     ObjectMapper objectMapper) {
        this.client = client;
        this.fileAccessApi = fileAccessApi;
        this.objectMapper = objectMapper;
    }

    @Override
    public String submit(SubmissionPayload payload) {
        List<Map<String, Object>> inlineFiles = new ArrayList<>();
        StringBuilder text = new StringBuilder(payload.manualText() == null ? "" : payload.manualText());
        for (Long fileId : payload.fileIds()) {
            var meta = fileAccessApi.find(fileId).orElse(null);
            if (meta == null) {
                continue;
            }
            if (isTextLike(meta.contentType(), meta.originalName())) {
                try (InputStream in = fileAccessApi.openStream(fileId)) {
                    String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    text.append("\n\n【文件 ").append(meta.originalName()).append("】\n")
                            .append(content, 0, Math.min(content.length(), MAX_INLINE_CHARS));
                } catch (Exception e) {
                    log.warn("读取文本附件失败 fileId={}", fileId, e);
                }
            } else {
                inlineFiles.add(Map.of("fileId", fileId, "name", meta.originalName(),
                        "contentType", meta.contentType()));
            }
        }

        Map<String, Object> body = Map.of(
                "reportId", payload.reportId(),
                "inputRevision", payload.revision(),
                "attempt", payload.attempt(),
                "idempotencyKey", payload.idempotencyKey(),
                "residentName", payload.residentName() == null ? "" : payload.residentName(),
                "manualText", text.toString(),
                "metrics", readMetrics(payload.metricsJson()),
                "fileIds", payload.fileIds(),
                "binaryFiles", inlineFiles);
        JsonNode response = client.post("/internal/v1/report-jobs", body);
        String jobId = response.path("jobId").asText("");
        if (jobId.isBlank()) {
            throw new IllegalStateException("AI 服务未返回 jobId");
        }
        return jobId;
    }

    private boolean isTextLike(String contentType, String name) {
        String lower = name == null ? "" : name.toLowerCase();
        return (contentType != null && contentType.startsWith("text/"))
                || lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".csv");
    }

    private List<Object> readMetrics(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<List<Object>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }
}
