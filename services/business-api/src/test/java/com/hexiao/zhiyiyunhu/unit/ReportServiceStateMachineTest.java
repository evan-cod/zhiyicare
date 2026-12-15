package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportService;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.IntegrationSubmission;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportInput;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportInputFile;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportStatus;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportReview;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.SaveInputRequest;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.AiReportMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.IntegrationSubmissionMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.ReportInputFileMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.ReportInputMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.ReportReviewMapper;
import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi;
import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi.FileMeta;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.identity.api.IdentityApi;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.modules.resident.infrastructure.ResidentMapper;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ReportServiceStateMachineTest {

    private static final CurrentUserView ACTOR = new CurrentUserView(9L, "supervisor", "主管",
            List.of("SUPERVISOR"), List.of("report:create", "report:review", "report:read"));

    private AiReportMapper reportMapper;
    private ReportInputMapper inputMapper;
    private ReportInputFileMapper inputFileMapper;
    private FileAccessApi fileAccessApi;
    private List<ReportInputFile> inputFiles;
    private ReportReviewMapper reviewMapper;
    private IntegrationSubmissionMapper submissionMapper;
    private ReportService service;
    private AiReport report;
    private ReportInput input;

    @BeforeEach
    void setUp() {
        reportMapper = mock(AiReportMapper.class);
        inputMapper = mock(ReportInputMapper.class);
        inputFileMapper = mock(ReportInputFileMapper.class);
        reviewMapper = mock(ReportReviewMapper.class);
        submissionMapper = mock(IntegrationSubmissionMapper.class);
        ResidentAccessApi accessApi = mock(ResidentAccessApi.class);
        fileAccessApi = mock(FileAccessApi.class);
        service = new ReportService(reportMapper, inputMapper, inputFileMapper, reviewMapper,
                submissionMapper, fileAccessApi, accessApi, mock(ResidentMapper.class),
                mock(IdentityApi.class), new ObjectMapper(),
                Clock.fixed(Instant.parse("2026-12-05T00:00:00Z"), ZoneOffset.UTC));
        when(accessApi.canAccess(ACTOR.id(), true, 7L)).thenReturn(true);
        inputFiles = List.of();
        when(inputFileMapper.selectList(any())).thenAnswer(invocation -> inputFiles);
        when(reportMapper.updateById(any(AiReport.class))).thenReturn(1);
        when(inputMapper.updateById(any(ReportInput.class))).thenReturn(1);

        report = report(ReportStatus.Execution.DRAFT, ReportStatus.Review.NOT_READY);
        input = input(ReportInput.DRAFT);
        when(reportMapper.selectById(1L)).thenReturn(report);
        when(inputMapper.selectOne(any())).thenReturn(input);
    }

    @Test
    void submitFreezesDraftAndRetryReusesItWithANewAttempt() {
        var submitted = service.submit(ACTOR, 1L);
        assertThat(submitted.attempt()).isEqualTo(1);
        assertThat(input.getStatus()).isEqualTo(ReportInput.SUBMITTED);
        assertThat(report.getExecutionStatus()).isEqualTo(ReportStatus.Execution.SUBMITTING);

        report.setExecutionStatus(ReportStatus.Execution.FAILED);
        clearInvocations(inputMapper);
        var retried = service.retry(ACTOR, 1L);
        assertThat(retried.attempt()).isEqualTo(2);
        verify(inputMapper, never()).updateById(any(ReportInput.class));

        ArgumentCaptor<IntegrationSubmission> outbox = ArgumentCaptor.forClass(IntegrationSubmission.class);
        verify(submissionMapper, org.mockito.Mockito.times(2)).insert(outbox.capture());
        assertThat(outbox.getAllValues().get(0).getIdempotencyKey()).isEqualTo("report:1:r2:a1");
        assertThat(outbox.getAllValues().get(1).getIdempotencyKey()).isEqualTo("report:1:r2:a2");
    }

    @Test
    void submitAndRetryRejectEveryOtherState() {
        for (String state : List.of(ReportStatus.Execution.FAILED, ReportStatus.Execution.CANCELLED,
                ReportStatus.Execution.SUCCEEDED, ReportStatus.Execution.NEEDS_INPUT,
                ReportStatus.Execution.QUEUED)) {
            report.setExecutionStatus(state);
            assertThatThrownBy(() -> service.submit(ACTOR, 1L)).isInstanceOf(BusinessException.class);
        }
        input.setStatus(ReportInput.SUBMITTED);
        report.setExecutionStatus(ReportStatus.Execution.DRAFT);
        assertThatThrownBy(() -> service.submit(ACTOR, 1L)).isInstanceOf(BusinessException.class);

        for (String state : List.of(ReportStatus.Execution.DRAFT, ReportStatus.Execution.SUCCEEDED,
                ReportStatus.Execution.NEEDS_INPUT, ReportStatus.Execution.RUNNING)) {
            report.setExecutionStatus(state);
            assertThatThrownBy(() -> service.retry(ACTOR, 1L)).isInstanceOf(BusinessException.class);
        }
        verify(submissionMapper, never()).insert(any(IntegrationSubmission.class));
    }

    @Test
    void saveInputIsStrictlyDraftOnly() {
        report.setExecutionStatus(ReportStatus.Execution.FAILED);
        assertThatThrownBy(() -> service.saveInput(ACTOR, 1L, inputRequest()))
                .isInstanceOf(BusinessException.class);
        report.setExecutionStatus(ReportStatus.Execution.DRAFT);
        input.setStatus(ReportInput.SUBMITTED);
        assertThatThrownBy(() -> service.saveInput(ACTOR, 1L, inputRequest()))
                .isInstanceOf(BusinessException.class);
        verify(inputMapper, never()).updateById(any(ReportInput.class));
    }

    @Test
    void revisionIsExplicitForNeedsInputAndTerminalReviewDecisions() {
        SaveInputRequest request = inputRequest();
        report.setExecutionStatus(ReportStatus.Execution.NEEDS_INPUT);
        assertThat(service.createRevision(ACTOR, 1L, request)).isEqualTo(3);
        assertThat(report.getCurrentAttempt()).isZero();
        assertThat(report.getExecutionStatus()).isEqualTo(ReportStatus.Execution.DRAFT);

        for (String reviewState : List.of(ReportStatus.Review.NEEDS_MORE_INPUT,
                ReportStatus.Review.REJECTED, ReportStatus.Review.CONFIRMED)) {
            report = report(ReportStatus.Execution.SUCCEEDED, reviewState);
            when(reportMapper.selectById(1L)).thenReturn(report);
            assertThat(service.createRevision(ACTOR, 1L, request)).isEqualTo(3);
            assertThat(report.getReviewStatus()).isEqualTo(ReportStatus.Review.NOT_READY);
        }

        report = report(ReportStatus.Execution.FAILED, ReportStatus.Review.NOT_READY);
        when(reportMapper.selectById(1L)).thenReturn(report);
        assertThatThrownBy(() -> service.createRevision(ACTOR, 1L, request))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void reviewRequiresAllVersionsAndZeroRowUpdateCannotAppendHistory() {
        report = report(ReportStatus.Execution.SUCCEEDED, ReportStatus.Review.PENDING);
        report.setCurrentResultVersion(1);
        report.setCurrentAttempt(1);
        report.setVersion(4);
        when(reportMapper.selectById(1L)).thenReturn(report);

        assertThatThrownBy(() -> service.review(ACTOR, 1L, "CONFIRMED", null,
                2, 1, 1, null))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        verify(reviewMapper, never()).insert(any(ReportReview.class));

        when(reportMapper.updateById(report)).thenReturn(0);
        assertThatThrownBy(() -> service.review(ACTOR, 1L, "CONFIRMED", null,
                2, 1, 1, 4))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.VERSION_CONFLICT));
        verify(reviewMapper, never()).insert(any(ReportReview.class));
    }

    @Test
    void reviewAppendsHistoryOnlyAfterSuccessfulVersionedUpdate() {
        report = report(ReportStatus.Execution.SUCCEEDED, ReportStatus.Review.PENDING);
        report.setCurrentResultVersion(1);
        report.setCurrentAttempt(1);
        report.setVersion(4);
        when(reportMapper.selectById(1L)).thenReturn(report);

        service.review(ACTOR, 1L, "CONFIRMED", null, 2, 1, 1, 4);

        assertThat(report.getReviewStatus()).isEqualTo(ReportStatus.Review.CONFIRMED);
        verify(reportMapper).updateById(report);
        verify(reviewMapper).insert(any(ReportReview.class));
    }

    @Test
    void savingInputFreezesAttachmentDigestSnapshot() {
        String uppercaseSha = "A".repeat(64);
        when(fileAccessApi.find(30L)).thenReturn(Optional.of(new FileMeta(
                30L, "synthetic.pdf", "application/pdf", 128, uppercaseSha, "STAGED", ACTOR.id())));

        service.saveInput(ACTOR, 1L, new SaveInputRequest("合成草稿", List.of(), List.of(30L)));

        ArgumentCaptor<ReportInputFile> link = ArgumentCaptor.forClass(ReportInputFile.class);
        verify(inputFileMapper).insert(link.capture());
        assertThat(link.getValue().getFileSha256()).isEqualTo(uppercaseSha.toLowerCase());
        assertThat(link.getValue().getInputId()).isEqualTo(3L);
    }

    @Test
    void submitRejectsMissingOrChangedAttachmentDigestBeforeWritingOutbox() {
        ReportInputFile missing = inputFile(null);
        ReportInputFile changed = inputFile("b".repeat(64));
        when(fileAccessApi.find(30L)).thenReturn(Optional.of(new FileMeta(
                30L, "synthetic.pdf", "application/pdf", 128, "a".repeat(64), "ATTACHED", ACTOR.id())));
        when(fileAccessApi.isAttachedTo(30L, ReportService.BUSINESS_TYPE, 1L)).thenReturn(true);

        inputFiles = List.of(missing);
        assertThatThrownBy(() -> service.submit(ACTOR, 1L))
                .isInstanceOf(BusinessException.class).hasMessageContaining("摘要");
        inputFiles = List.of(changed);
        assertThatThrownBy(() -> service.submit(ACTOR, 1L))
                .isInstanceOf(BusinessException.class).hasMessageContaining("摘要");

        assertThat(report.getExecutionStatus()).isEqualTo(ReportStatus.Execution.DRAFT);
        verify(submissionMapper, never()).insert(any(IntegrationSubmission.class));
    }

    private ReportInputFile inputFile(String sha256) {
        ReportInputFile value = new ReportInputFile();
        value.setInputId(3L);
        value.setFileId(30L);
        value.setFileSha256(sha256);
        return value;
    }

    private AiReport report(String execution, String review) {
        AiReport value = new AiReport();
        value.setId(1L);
        value.setResidentId(7L);
        value.setCurrentRevision(2);
        value.setCurrentAttempt(0);
        value.setCurrentResultVersion(0);
        value.setExecutionStatus(execution);
        value.setReviewStatus(review);
        value.setVersion(0);
        return value;
    }

    private ReportInput input(String status) {
        ReportInput value = new ReportInput();
        value.setId(3L);
        value.setReportId(1L);
        value.setRevision(2);
        value.setStatus(status);
        value.setManualText("合成报告输入");
        value.setMetricsJson("[]");
        return value;
    }

    private SaveInputRequest inputRequest() {
        return new SaveInputRequest("新草稿", List.of(), List.of());
    }
}
