package com.hexiao.zhiyiyunhu.modules.aireport.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.platform.ai.AiServiceClient;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/** 只提交不可变输入描述符；附件内容由 Python 通过版本化授权另行读取。 */
@Component
@Primary
public class AiServiceReportSubmission implements ReportSubmissionPort {

    private final AiServiceClient client;
    private final ObjectMapper objectMapper;

    public AiServiceReportSubmission(AiServiceClient client, ObjectMapper objectMapper) {
        this.client = client;
        this.objectMapper = objectMapper;
    }

    @Override
    public String submit(SubmissionPayload payload) {
        Map<String, Object> body = Map.of(
                "reportId", payload.reportId(),
                "inputRevision", payload.revision(),
                "attempt", payload.attempt(),
                "idempotencyKey", payload.idempotencyKey(),
                "manualText", payload.manualText() == null ? "" : payload.manualText(),
                "metrics", readMetrics(payload.metricsJson()),
                "files", payload.files());
        JsonNode response = client.post("/internal/v1/report-jobs", body);
        String jobId = response.path("jobId").asText("");
        if (jobId.isBlank()) {
            throw new IllegalStateException("AI 服务未返回 jobId");
        }
        return jobId;
    }

    private List<Object> readMetrics(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception e) {
            throw new IllegalStateException("报告指标 JSON 无法解析", e);
        }
    }
}
