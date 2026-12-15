package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportFileAccessService;
import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportService;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.IntegrationSubmission;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportInput;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportInputFile;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.AiReportMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.IntegrationSubmissionMapper;
import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi;
import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi.FileMeta;
import com.hexiao.zhiyiyunhu.modules.file.application.FileGrantProperties;
import com.hexiao.zhiyiyunhu.modules.file.application.HmacFileGrantService;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ReportFileAccessServiceTest {

    private static final String SHA256 = "a".repeat(64);
    private static final String OPERATION_ID = "report:1:r2:a1";

    private AiReport report;
    private IntegrationSubmission submission;
    private FileAccessApi files;
    private ReportFileAccessService service;

    @BeforeEach
    void setUp() {
        AiReportMapper reports = mock(AiReportMapper.class);
        IntegrationSubmissionMapper submissions = mock(IntegrationSubmissionMapper.class);
        files = mock(FileAccessApi.class);
        ReportInput input = new ReportInput();
        input.setId(3L);
        input.setReportId(1L);
        input.setRevision(2);
        ReportInputFile link = new ReportInputFile();
        link.setInputId(3L);
        link.setFileId(30L);
        link.setFileSha256(SHA256);
        ReportService reportService = mock(ReportService.class, invocation -> switch (invocation.getMethod().getName()) {
            case "currentInput" -> input;
            case "inputFilesOf" -> List.of(link);
            default -> org.mockito.Mockito.RETURNS_DEFAULTS.answer(invocation);
        });
        FileGrantProperties properties = new FileGrantProperties();
        properties.setGrantSecret("synthetic-report-grant-test-secret");
        properties.setGrantTtlSeconds(60);
        HmacFileGrantService grants = new HmacFileGrantService(properties,
                Clock.fixed(Instant.parse("2026-12-05T00:00:00Z"), ZoneOffset.UTC), new ObjectMapper());
        service = new ReportFileAccessService(reports, submissions, reportService, files, grants);

        report = new AiReport();
        report.setId(1L);
        report.setCurrentRevision(2);
        report.setCurrentAttempt(1);
        when(reports.selectById(1L)).thenReturn(report);
        submission = new IntegrationSubmission();
        submission.setBusinessId(1L);
        submission.setInputRevision(2);
        submission.setAttempt(1);
        submission.setIdempotencyKey(OPERATION_ID);
        when(submissions.selectOne(any())).thenReturn(submission);
        when(files.find(30L)).thenReturn(Optional.of(new FileMeta(
                30L, "synthetic.pdf", "application/pdf", 9, SHA256, "ATTACHED", 9L)));
        when(files.isAttachedTo(30L, ReportService.BUSINESS_TYPE, 1L)).thenReturn(true);
        when(files.openStream(30L)).thenReturn(new ByteArrayInputStream(
                "synthetic".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void issuedGrantReadsOnlyTheBoundImmutableFile() throws Exception {
        String grant = service.issueGrant(1L, 2, 30L, 1, OPERATION_ID);

        var content = service.openInternal(1L, 2, 30L, grant);

        assertThat(content.sha256()).isEqualTo(SHA256);
        assertThat(new String(content.content().readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("synthetic");
    }

    @Test
    void grantCannotBeReplayedAcrossReportRevisionAttemptOrFile() {
        String grant = service.issueGrant(1L, 2, 30L, 1, OPERATION_ID);

        assertThatThrownBy(() -> service.openInternal(2L, 2, 30L, grant))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.openInternal(1L, 3, 30L, grant))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.openInternal(1L, 2, 31L, grant))
                .isInstanceOf(BusinessException.class);
        report.setCurrentAttempt(2);
        assertThatThrownBy(() -> service.openInternal(1L, 2, 30L, grant))
                .isInstanceOf(BusinessException.class).hasMessageContaining("执行版本已失效");
    }

    @Test
    void grantRequiresExactSubmissionKeyAndCurrentAttachmentDigest() {
        submission.setIdempotencyKey("report:1:r2:a2");
        assertThatThrownBy(() -> service.issueGrant(1L, 2, 30L, 1, OPERATION_ID))
                .isInstanceOf(BusinessException.class).hasMessageContaining("提交坐标不匹配");

        submission.setIdempotencyKey(OPERATION_ID);
        when(files.isAttachedTo(30L, ReportService.BUSINESS_TYPE, 1L)).thenReturn(false);
        assertThatThrownBy(() -> service.issueGrant(1L, 2, 30L, 1, OPERATION_ID))
                .isInstanceOf(BusinessException.class).hasMessageContaining("业务绑定已失效");
    }
}
