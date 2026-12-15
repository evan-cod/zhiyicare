package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportCallbackService;
import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportService;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportInput;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportInputFile;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportResult;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportStatus;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportCallbackDtos.AnalysisCallback;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.AiReportMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.IntegrationCallbackMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.ReportResultMapper;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ReportCallbackServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private AiReportMapper reportMapper;
    private ReportResultMapper resultMapper;
    private ReportCallbackService service;
    private AiReport report;
    private ReportInput input;
    private List<ReportInputFile> inputFiles;

    @BeforeEach
    void setUp() {
        reportMapper = mock(AiReportMapper.class);
        resultMapper = mock(ReportResultMapper.class);
        IntegrationCallbackMapper callbackMapper = mock(IntegrationCallbackMapper.class);
        when(callbackMapper.selectCount(any())).thenReturn(0L);
        ReportService reportService = mock(ReportService.class, invocation -> switch (invocation.getMethod().getName()) {
            case "currentInput" -> input;
            case "inputFilesOf" -> inputFiles;
            default -> org.mockito.Mockito.RETURNS_DEFAULTS.answer(invocation);
        });
        service = new ReportCallbackService(reportMapper, resultMapper, callbackMapper, reportService,
                objectMapper, Clock.fixed(Instant.parse("2026-12-05T00:00:00Z"), ZoneOffset.UTC));
        report = new AiReport();
        report.setId(1L);
        report.setCurrentRevision(2);
        report.setCurrentAttempt(1);
        report.setCurrentResultVersion(1);
        report.setCurrentJobId("job-1");
        report.setExecutionStatus(ReportStatus.Execution.RUNNING);
        report.setReviewStatus(ReportStatus.Review.NOT_READY);
        report.setVersion(2);
        when(reportMapper.selectById(1L)).thenReturn(report);
        input = new ReportInput();
        input.setId(3L);
        input.setReportId(1L);
        input.setRevision(2);
        inputFiles = List.of();
    }

    @Test
    void sameVersionRunningToTerminalUpdatesExistingResultRow() {
        ReportResult existing = new ReportResult();
        existing.setId(8L);
        existing.setReportId(1L);
        existing.setAttempt(1);
        existing.setResultVersion(1);
        existing.setResultDigest("digest-running");
        when(resultMapper.selectOne(any())).thenReturn(existing);
        when(resultMapper.updateById(existing)).thenReturn(1);
        when(reportMapper.updateById(report)).thenReturn(1);

        var ack = service.handle(callback("event-running-done", "SUCCEEDED", 1));

        assertThat(ack.outcome()).isEqualTo("APPLIED");
        assertThat(existing.getSummary()).isEqualTo("合成摘要");
        assertThat(existing.getResultDigest()).isEqualTo("digest-1");
        assertThat(report.getExecutionStatus()).isEqualTo(ReportStatus.Execution.SUCCEEDED);
        assertThat(report.getReviewStatus()).isEqualTo(ReportStatus.Review.PENDING);
        verify(resultMapper).updateById(existing);
    }

    @Test
    void repeatedTerminalAtSameVersionIsDeduplicatedWithoutAnotherResultWrite() {
        report.setExecutionStatus(ReportStatus.Execution.SUCCEEDED);
        report.setReviewStatus(ReportStatus.Review.PENDING);
        clearInvocations(resultMapper, reportMapper);

        var ack = service.handle(callback("event-terminal-duplicate", "SUCCEEDED", 1));

        assertThat(ack.outcome()).isEqualTo("IGNORED_DUPLICATE");
        verify(resultMapper, never()).insert(any(ReportResult.class));
        verify(resultMapper, never()).updateById(any(ReportResult.class));
        verify(reportMapper, never()).updateById(any(AiReport.class));
    }

    @Test
    void cancelledAttemptCannotBeRevivedByLateHigherVersionResult() {
        report.setExecutionStatus(ReportStatus.Execution.CANCELLED);
        var ack = service.handle(callback("event-late", "SUCCEEDED", 2));
        assertThat(ack.outcome()).isEqualTo("IGNORED_STALE");
        verify(resultMapper, never()).insert(any(ReportResult.class));
        verify(reportMapper, never()).updateById(any(AiReport.class));
    }

    @Test
    void reviewedVersionRequiresExplicitRevisionEvenForLateHigherResult() {
        report.setExecutionStatus(ReportStatus.Execution.SUCCEEDED);
        report.setReviewStatus(ReportStatus.Review.CONFIRMED);
        var ack = service.handle(callback("event-after-confirm", "SUCCEEDED", 2));
        assertThat(ack.outcome()).isEqualTo("IGNORED_STALE");
        assertThat(report.getReviewStatus()).isEqualTo(ReportStatus.Review.CONFIRMED);
        verify(reportMapper, never()).updateById(any(AiReport.class));
    }

    @Test
    void succeededResultPersistsExtendedFieldsForExactRevision() throws Exception {
        String sha = "a".repeat(64);
        inputFiles = List.of(inputFile(30L, sha));
        when(reportMapper.updateById(report)).thenReturn(1);
        var reference = objectMapper.readTree("""
                {"fileId":30,"status":"COMPLETE","sha256":"%s"}
                """.formatted(sha));
        var warning = objectMapper.readTree("""
                {"code":"OCR_PARTIAL","severity":"WARNING","message":"合成提示"}
                """);
        var metadata = objectMapper.readTree("{\"model\":\"synthetic-model\"}");

        var ack = service.handle(extendedCallback("event-complete", 2, 1,
                List.of(warning), List.of(reference), metadata));

        assertThat(ack.outcome()).isEqualTo("APPLIED");
        ArgumentCaptor<ReportResult> inserted = ArgumentCaptor.forClass(ReportResult.class);
        verify(resultMapper).insert(inserted.capture());
        ReportResult row = inserted.getValue();
        assertThat(row.getInputRevision()).isEqualTo(2);
        assertThat(row.getAttempt()).isEqualTo(1);
        assertThat(row.getResultVersion()).isEqualTo(1);
        assertThat(objectMapper.readTree(row.getWarnings())).isEqualTo(objectMapper.readTree("[" + warning + "]"));
        assertThat(objectMapper.readTree(row.getSourceReferences())).isEqualTo(
                objectMapper.readTree("[" + reference + "]"));
        assertThat(objectMapper.readTree(row.getModelMetadata())).isEqualTo(metadata);
        assertThat(report.getReviewStatus()).isEqualTo(ReportStatus.Review.PENDING);
    }

    @Test
    void succeededResultWithBlockingWarningCannotEnterPendingReview() throws Exception {
        var warning = objectMapper.readTree("""
                {"code":"OCR_FAILED","severity":"BLOCKING","message":"合成阻断"}
                """);

        assertThatThrownBy(() -> service.handle(extendedCallback(
                "event-blocking", 2, 1, List.of(warning), List.of(), null)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("阻断告警");

        assertThat(report.getReviewStatus()).isEqualTo(ReportStatus.Review.NOT_READY);
        verify(resultMapper, never()).insert(any(ReportResult.class));
        verify(reportMapper, never()).updateById(any(AiReport.class));
    }

    @Test
    void succeededResultRequiresCompleteSourcesAndMatchingDigest() throws Exception {
        inputFiles = List.of(inputFile(30L, "a".repeat(64)));
        var complete = objectMapper.readTree("""
                {"fileId":30,"status":"COMPLETE","sha256":"%s"}
                """.formatted("a".repeat(64)));
        var wrongDigest = objectMapper.readTree("""
                {"fileId":30,"status":"COMPLETE","sha256":"%s"}
                """.formatted("b".repeat(64)));
        var extra = objectMapper.readTree("""
                {"fileId":31,"status":"COMPLETE","sha256":"%s"}
                """.formatted("a".repeat(64)));

        assertThatThrownBy(() -> service.handle(extendedCallback(
                "event-missing-source", 2, 1, List.of(), List.of(), null)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("完整来源");
        assertThatThrownBy(() -> service.handle(extendedCallback(
                "event-wrong-digest", 2, 1, List.of(), List.of(wrongDigest), null)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("完整来源");
        assertThatThrownBy(() -> service.handle(extendedCallback(
                "event-duplicate-source", 2, 1, List.of(), List.of(complete, complete), null)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("不完整");
        assertThatThrownBy(() -> service.handle(extendedCallback(
                "event-extra-source", 2, 1, List.of(), List.of(complete, extra), null)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("不属于当前输入");

        verify(resultMapper, never()).insert(any(ReportResult.class));
        verify(reportMapper, never()).updateById(any(AiReport.class));
    }

    @Test
    void previousRevisionCannotOverwriteCurrentResult() {
        var stale = new AnalysisCallback("event-old-revision", 1L, "job-1", 1, 1, 2,
                "SUCCEEDED", "done", "旧摘要", List.of(), List.of(), "old-digest",
                List.of(), List.of(), null);

        var ack = service.handle(stale);

        assertThat(ack.outcome()).isEqualTo("IGNORED_STALE");
        verify(resultMapper, never()).insert(any(ReportResult.class));
        verify(resultMapper, never()).updateById(any(ReportResult.class));
        verify(reportMapper, never()).updateById(any(AiReport.class));
    }

    @Test
    void maximumContractSummaryIsStoredWithoutJavaTruncation() {
        String summary = "摘".repeat(5000);
        when(reportMapper.updateById(report)).thenReturn(1);
        var callback = new AnalysisCallback("event-long-summary", 1L, "job-1", 2, 1, 1,
                "SUCCEEDED", "done", summary, List.of(), List.of(), "long-digest",
                List.of(), List.of(), null);

        var ack = service.handle(callback);

        assertThat(ack.outcome()).isEqualTo("APPLIED");
        assertThat(report.getSummary()).isEqualTo(summary);
        ArgumentCaptor<ReportResult> inserted = ArgumentCaptor.forClass(ReportResult.class);
        verify(resultMapper).insert(inserted.capture());
        assertThat(inserted.getValue().getSummary()).isEqualTo(summary);
    }

    private ReportInputFile inputFile(Long fileId, String sha256) {
        ReportInputFile value = new ReportInputFile();
        value.setInputId(3L);
        value.setFileId(fileId);
        value.setFileSha256(sha256);
        return value;
    }

    private AnalysisCallback extendedCallback(String eventId, int revision, int resultVersion,
                                              List<JsonNode> warnings, List<JsonNode> references,
                                              JsonNode metadata) {
        return new AnalysisCallback(eventId, 1L, "job-1", revision, 1, resultVersion, "SUCCEEDED", "done",
                "合成摘要", List.of(), List.of(), "digest-" + resultVersion, warnings, references, metadata);
    }

    private AnalysisCallback callback(String eventId, String status, int resultVersion) {
        return new AnalysisCallback(eventId, 1L, "job-1", 2, 1, resultVersion, status, "done",
                "合成摘要", List.of(), List.of(), "digest-" + resultVersion,
                List.of(), List.of(), null);
    }
}
