package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.application.AiServiceReportSubmission;
import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportSubmissionPort.FileDescriptor;
import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportSubmissionPort.SubmissionPayload;
import com.hexiao.zhiyiyunhu.platform.ai.AiServiceClient;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AiServiceReportSubmissionTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private AiServiceClient client;
    private AiServiceReportSubmission submission;

    @BeforeEach
    void setUp() {
        client = mock(AiServiceClient.class);
        submission = new AiServiceReportSubmission(client, objectMapper);
    }

    @Test
    void submitsCompleteDescriptorsWithoutInlineOrTruncatedAttachmentContent() throws Exception {
        String manualText = "合成手工输入".repeat(3000);
        List<FileDescriptor> files = List.of(new FileDescriptor(
                30L, "synthetic.pdf", "application/pdf", 4096, "a".repeat(64)));
        when(client.post(eq("/internal/v1/report-jobs"), any())).thenReturn(
                objectMapper.readTree("{\"jobId\":\"job-synthetic\"}"));

        String jobId = submission.submit(new SubmissionPayload(1L, 2, 3, "report:1:r2:a3",
                manualText, files, "[{\"name\":\"收缩压\",\"rawValue\":\"128\"}]"));

        assertThat(jobId).isEqualTo("job-synthetic");
        ArgumentCaptor<Object> request = ArgumentCaptor.forClass(Object.class);
        verify(client).post(eq("/internal/v1/report-jobs"), request.capture());
        assertThat(request.getValue()).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) request.getValue();
        assertThat(body).containsOnlyKeys("reportId", "inputRevision", "attempt", "idempotencyKey",
                "manualText", "metrics", "files");
        assertThat(body.get("manualText")).isEqualTo(manualText);
        assertThat(body.get("files")).isEqualTo(files);
        assertThat(body.get("metrics")).isEqualTo(List.of(Map.of("name", "收缩压", "rawValue", "128")));
        assertThat(body).doesNotContainKeys("residentName", "residentNo", "binaryFiles", "fileIds", "jobGrant");
    }

    @Test
    void malformedMetricsFailBeforeAnyAiRequest() {
        SubmissionPayload payload = new SubmissionPayload(1L, 2, 3, "report:1:r2:a3",
                "合成输入", List.of(), "not-json");

        assertThatThrownBy(() -> submission.submit(payload))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("指标 JSON");
        verify(client, never()).post(any(), any());
    }
}
