package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportCallbackService;
import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportReconciliationService;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportResult;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportStatus;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportCallbackDtos.AnalysisCallback;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportCallbackDtos.CallbackAck;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.AiReportMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.ReportResultMapper;
import com.hexiao.zhiyiyunhu.platform.ai.AiServiceClient;
import java.util.ArrayList;
import java.util.List;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ReportReconciliationServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private AiReportMapper reportMapper;
    private ReportResultMapper resultMapper;
    private ReportCallbackService callbacks;
    private AiServiceClient client;
    private ReportReconciliationService service;
    private AiReport report;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(
                new MybatisConfiguration(), "reconciliation-test"), AiReport.class);
        reportMapper = mock(AiReportMapper.class);
        resultMapper = mock(ReportResultMapper.class);
        callbacks = mock(ReportCallbackService.class);
        client = mock(AiServiceClient.class);
        service = new ReportReconciliationService(reportMapper, resultMapper, callbacks, client, objectMapper);
        report = new AiReport();
        report.setId(1L);
        report.setCurrentJobId("job-1");
        report.setCurrentRevision(2);
        report.setCurrentAttempt(1);
        report.setCurrentResultVersion(0);
        report.setExecutionStatus(ReportStatus.Execution.QUEUED);
        report.setReviewStatus(ReportStatus.Review.NOT_READY);
        report.setVersion(2);
    }

    @Test
    void mismatchedAttemptCannotReachCallbackOrResultEndpoint() throws Exception {
        when(client.get("/internal/v1/report-jobs/job-1")).thenReturn(objectMapper.readTree("""
                {"jobId":"job-1","reportId":1,"inputRevision":2,"attempt":2,
                 "status":"SUCCEEDED","resultVersion":1}
                """));

        var progress = service.progress(report);

        assertThat(progress.executionStatus()).isEqualTo(ReportStatus.Execution.QUEUED);
        verify(client, never()).get("/internal/v1/report-jobs/job-1/result");
        verifyNoInteractions(callbacks);
    }

    @Test
    void terminalResultUsesSameCallbackPathAndExactCoordinates() throws Exception {
        when(client.get("/internal/v1/report-jobs/job-1")).thenReturn(objectMapper.readTree("""
                {"jobId":"job-1","reportId":1,"inputRevision":2,"attempt":1,
                 "status":"SUCCEEDED","stage":"done","progress":100,"resultVersion":1,
                 "syncStatus":"PENDING"}
                """));
        when(client.get("/internal/v1/report-jobs/job-1/result")).thenReturn(objectMapper.readTree("""
                {"jobId":"job-1","reportId":1,"inputRevision":2,"attempt":1,
                 "status":"SUCCEEDED","resultVersion":1,"resultDigest":"abc",
                 "result":{"summary":"合成摘要","abnormalItems":[],"needsInput":[],
                           "warnings":[{"code":"SYNTHETIC","severity":"WARNING"}],
                           "sourceReferences":[{"fileId":30,"status":"COMPLETE"}],
                           "modelMetadata":{"model":"synthetic-model"}}}
                """));
        when(callbacks.handle(org.mockito.ArgumentMatchers.any()))
                .thenReturn(new CallbackAck("APPLIED", "ok"));
        AiReport latest = new AiReport();
        latest.setId(1L);
        latest.setCurrentJobId("job-1");
        latest.setCurrentRevision(2);
        latest.setCurrentAttempt(1);
        latest.setCurrentResultVersion(1);
        latest.setExecutionStatus(ReportStatus.Execution.SUCCEEDED);
        latest.setVersion(3);
        when(reportMapper.selectById(1L)).thenReturn(latest);

        var progress = service.progress(report);

        ArgumentCaptor<AnalysisCallback> callback = ArgumentCaptor.forClass(AnalysisCallback.class);
        verify(callbacks).handle(callback.capture());
        assertThat(callback.getValue().inputRevision()).isEqualTo(2);
        assertThat(callback.getValue().attempt()).isEqualTo(1);
        assertThat(callback.getValue().resultVersion()).isEqualTo(1);
        assertThat(callback.getValue().warnings()).hasSize(1);
        assertThat(callback.getValue().warnings().get(0).path("code").asText()).isEqualTo("SYNTHETIC");
        assertThat(callback.getValue().sourceReferences()).hasSize(1);
        assertThat(callback.getValue().modelMetadata().path("model").asText()).isEqualTo("synthetic-model");
        assertThat(callback.getValue().eventId())
                .isEqualTo(ReportReconciliationService.callbackEventId("job-1", 1, "SUCCEEDED"));
        assertThat(progress.executionStatus()).isEqualTo(ReportStatus.Execution.SUCCEEDED);
        assertThat(progress.syncStatus()).isEqualTo("DELIVERED");
    }

    @Test
    void remoteProgressCannotLeakIntoRevisionCreatedDuringReconciliation() throws Exception {
        when(client.get("/internal/v1/report-jobs/job-1")).thenReturn(objectMapper.readTree("""
                {"jobId":"job-1","reportId":1,"inputRevision":2,"attempt":1,
                 "status":"RUNNING","stage":"analyze","progress":65,"resultVersion":0,
                 "syncStatus":"PENDING"}
                """));
        AiReport latest = new AiReport();
        latest.setId(1L);
        latest.setCurrentRevision(3);
        latest.setCurrentAttempt(0);
        latest.setCurrentResultVersion(0);
        latest.setExecutionStatus(ReportStatus.Execution.DRAFT);
        latest.setReviewStatus(ReportStatus.Review.NOT_READY);
        latest.setVersion(4);
        when(reportMapper.selectById(1L)).thenReturn(latest);

        var progress = service.progress(report);

        assertThat(progress.inputRevision()).isEqualTo(3);
        assertThat(progress.executionStatus()).isEqualTo(ReportStatus.Execution.DRAFT);
        assertThat(progress.stage()).isEqualTo("draft");
        assertThat(progress.progress()).isNull();
        assertThat(progress.resultVersion()).isZero();
        assertThat(progress.syncStatus()).isEqualTo("NOT_READY");
        verifyNoInteractions(callbacks);
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void stalledFirstBatchCannotStarveLaterActiveReports() {
        List<AiReport> first = new ArrayList<>();
        for (long id = 1; id <= 20; id++) {
            first.add(activeReport(id));
        }
        when(reportMapper.selectList(any())).thenReturn(first, List.of(activeReport(21L)));

        service.recoverActive();
        service.recoverActive();

        ArgumentCaptor<Wrapper<AiReport>> queries = ArgumentCaptor.forClass(Wrapper.class);
        verify(reportMapper, org.mockito.Mockito.times(2)).selectList(queries.capture());
        Wrapper<AiReport> second = queries.getAllValues().get(1);
        assertThat(second.getSqlSegment()).contains("id >");
        assertThat(((LambdaQueryWrapper<AiReport>) second).getParamNameValuePairs().values()).contains(20L);
        verify(client).get("/internal/v1/report-jobs/job-21");
    }

    private AiReport activeReport(long id) {
        AiReport value = new AiReport();
        value.setId(id);
        value.setCurrentJobId("job-" + id);
        value.setCurrentRevision(1);
        value.setCurrentAttempt(1);
        value.setCurrentResultVersion(0);
        value.setExecutionStatus(ReportStatus.Execution.QUEUED);
        value.setReviewStatus(ReportStatus.Review.NOT_READY);
        return value;
    }

    @Test
    void resultReadsMysqlInsteadOfProxyingMongo() {
        report.setCurrentResultVersion(3);
        report.setCurrentAttempt(2);
        report.setExecutionStatus(ReportStatus.Execution.SUCCEEDED);
        ReportResult row = new ReportResult();
        row.setReportId(1L);
        row.setInputRevision(2);
        row.setAttempt(2);
        row.setResultVersion(3);
        row.setSummary("MySQL 结果");
        row.setAbnormalItems("[]");
        row.setNeedsInput("[]");
        row.setWarnings("[{\"code\":\"SYNTHETIC\"}]");
        row.setSourceReferences("[{\"fileId\":30}]");
        row.setModelMetadata("{\"model\":\"synthetic-model\"}");
        row.setResultDigest("digest");
        when(resultMapper.selectOne(org.mockito.ArgumentMatchers.any())).thenReturn(row);

        var result = service.result(report);

        assertThat(result.inputRevision()).isEqualTo(2);
        assertThat(result.attempt()).isEqualTo(2);
        assertThat(result.resultVersion()).isEqualTo(3);
        assertThat(result.summary()).isEqualTo("MySQL 结果");
        assertThat(result.warnings().get(0).path("code").asText()).isEqualTo("SYNTHETIC");
        assertThat(result.sourceReferences().get(0).path("fileId").asLong()).isEqualTo(30L);
        assertThat(result.modelMetadata().path("model").asText()).isEqualTo("synthetic-model");
        verifyNoInteractions(client, callbacks);
    }
}
