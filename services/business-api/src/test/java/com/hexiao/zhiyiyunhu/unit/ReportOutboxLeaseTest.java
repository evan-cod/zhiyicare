package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportService;
import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportSubmissionPort;
import com.hexiao.zhiyiyunhu.modules.aireport.application.SubmissionDispatcher;
import com.hexiao.zhiyiyunhu.modules.aireport.application.SubmissionStateService;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.IntegrationSubmission;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportStatus;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.AiReportMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.IntegrationSubmissionMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

class ReportOutboxLeaseTest {

    private IntegrationSubmissionMapper submissionMapper;
    private AiReportMapper reportMapper;
    private SubmissionStateService states;

    @BeforeEach
    void setUp() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "report-test");
        TableInfoHelper.initTableInfo(assistant, IntegrationSubmission.class);
        TableInfoHelper.initTableInfo(assistant, AiReport.class);
        submissionMapper = mock(IntegrationSubmissionMapper.class);
        reportMapper = mock(AiReportMapper.class);
        states = new SubmissionStateService(submissionMapper, reportMapper,
                Clock.fixed(Instant.parse("2026-12-05T00:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void lateOldOwnerCannotFinalizeOrFailNewOwnersClaim() {
        IntegrationSubmission claim = claim();
        when(submissionMapper.update(eq(null), any())).thenReturn(0);

        assertThat(states.delivered(claim, "old-owner", "job-late")).isFalse();
        assertThat(states.failed(claim, "old-owner", "late failure", 8)).isFalse();
        assertThat(states.discard(claim, "old-owner", "stale")).isFalse();
        verifyNoInteractions(reportMapper);
    }

    @Test
    void failedClaimClaimReturnsNullWithoutReadingPayload() {
        when(submissionMapper.update(eq(null), any())).thenReturn(0);
        assertThat(states.claim(claim(), "new-owner")).isNull();
        verify(submissionMapper, never()).selectById(any());
    }

    @Test
    void dispatcherUsesTransactionalStateServiceButNotHttpTransaction() throws Exception {
        assertThat(SubmissionDispatcher.class.getMethod("dispatchOne", IntegrationSubmission.class)
                .getAnnotation(Transactional.class)).isNull();
        assertThat(SubmissionStateService.class.getMethod("claim", IntegrationSubmission.class, String.class)
                .getAnnotation(Transactional.class)).isNotNull();
        assertThat(SubmissionStateService.class.getMethod("delivered",
                IntegrationSubmission.class, String.class, String.class)
                .getAnnotation(Transactional.class)).isNotNull();
    }

    @Test
    void staleRevisionIsDiscardedWithoutHttpOrEndlessRetry() {
        SubmissionStateService stateService = mock(SubmissionStateService.class);
        AiReportMapper reports = mock(AiReportMapper.class);
        ReportSubmissionPort port = mock(ReportSubmissionPort.class);
        IntegrationSubmission candidate = claim();
        when(stateService.claim(any(), any())).thenReturn(candidate);
        AiReport current = new AiReport();
        current.setId(1L);
        current.setCurrentRevision(2);
        current.setCurrentAttempt(2);
        current.setExecutionStatus(ReportStatus.Execution.SUBMITTING);
        when(reports.selectById(1L)).thenReturn(current);
        SubmissionDispatcher dispatcher = new SubmissionDispatcher(stateService, reports,
                mock(ReportService.class), port);

        dispatcher.dispatchOne(candidate);

        verify(stateService).discard(eq(candidate), any(), any());
        verify(port, never()).submit(any());
    }

    private IntegrationSubmission claim() {
        IntegrationSubmission value = new IntegrationSubmission();
        value.setId(5L);
        value.setBusinessId(1L);
        value.setInputRevision(1);
        value.setAttempt(1);
        value.setIdempotencyKey("report:1:r1:a1");
        value.setStatus(IntegrationSubmission.DELIVERING);
        value.setAttemptCount(2);
        value.setVersion(3);
        value.setLeaseOwner("old-owner");
        return value;
    }
}
