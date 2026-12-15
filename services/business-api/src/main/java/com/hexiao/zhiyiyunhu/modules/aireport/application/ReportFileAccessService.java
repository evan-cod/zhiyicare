package com.hexiao.zhiyiyunhu.modules.aireport.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.IntegrationSubmission;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportInput;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportInputFile;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.AiReportMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.IntegrationSubmissionMapper;
import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi;
import com.hexiao.zhiyiyunhu.modules.file.api.FileGrantApi;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Objects;
import org.springframework.stereotype.Service;

/** 报告不可变输入附件的即时授权与流式读取。 */
@Service
public class ReportFileAccessService {

    public static final String GRANT_AUDIENCE = "REPORT";
    public static final String GRANT_HEADER = "X-File-Grant";

    private final AiReportMapper reportMapper;
    private final IntegrationSubmissionMapper submissionMapper;
    private final ReportService reportService;
    private final FileAccessApi fileAccessApi;
    private final FileGrantApi fileGrantApi;

    public ReportFileAccessService(AiReportMapper reportMapper, IntegrationSubmissionMapper submissionMapper,
                                   ReportService reportService, FileAccessApi fileAccessApi,
                                   FileGrantApi fileGrantApi) {
        this.reportMapper = reportMapper;
        this.submissionMapper = submissionMapper;
        this.reportService = reportService;
        this.fileAccessApi = fileAccessApi;
        this.fileGrantApi = fileGrantApi;
    }

    public String issueGrant(Long reportId, Integer revision, Long fileId,
                             Integer attempt, String idempotencyKey) {
        BoundFile bound = boundFile(reportId, revision, fileId, attempt, idempotencyKey);
        return fileGrantApi.issue(GRANT_AUDIENCE, reportId, revision.longValue(), fileId,
                bound.link.getFileSha256(), attempt, idempotencyKey);
    }

    public ReportFileContent openInternal(Long reportId, Integer revision, Long fileId, String grant) {
        FileGrantApi.FileGrantClaims claims = fileGrantApi.verify(grant, GRANT_AUDIENCE);
        BoundFile bound = boundFile(reportId, revision, fileId, claims.attempt(), claims.operationId());
        if (!Objects.equals(claims.businessId(), reportId)
                || !Objects.equals(claims.versionId(), revision == null ? null : revision.longValue())
                || !Objects.equals(claims.fileId(), fileId)
                || !sameDigest(claims.sha256(), bound.link.getFileSha256())) {
            throw BusinessException.forbidden("文件授权与报告输入版本不匹配");
        }
        return new ReportFileContent(bound.meta, bound.link.getFileSha256(),
                fileAccessApi.openStream(fileId));
    }

    private BoundFile boundFile(Long reportId, Integer revision, Long fileId,
                                Integer attempt, String idempotencyKey) {
        AiReport report = reportMapper.selectById(reportId);
        if (report == null || !Objects.equals(report.getCurrentRevision(), revision)
                || !Objects.equals(report.getCurrentAttempt(), attempt)) {
            throw BusinessException.forbidden("报告输入或执行版本已失效");
        }
        IntegrationSubmission submission = submissionMapper.selectOne(Wrappers.<IntegrationSubmission>lambdaQuery()
                .eq(IntegrationSubmission::getIdempotencyKey, idempotencyKey)
                .last("LIMIT 1"));
        if (submission == null || !Objects.equals(submission.getIdempotencyKey(), idempotencyKey)
                || !Objects.equals(submission.getBusinessId(), reportId)
                || !Objects.equals(submission.getInputRevision(), revision)
                || !Objects.equals(submission.getAttempt(), attempt)) {
            throw BusinessException.forbidden("报告附件授权与提交坐标不匹配");
        }
        ReportInput input = reportService.currentInput(report);
        ReportInputFile link = reportService.inputFilesOf(input.getId()).stream()
                .filter(candidate -> Objects.equals(candidate.getFileId(), fileId))
                .findFirst().orElseThrow(() -> BusinessException.forbidden("附件不属于当前输入版本"));
        FileAccessApi.FileMeta meta = fileAccessApi.find(fileId)
                .orElseThrow(() -> BusinessException.notFound("报告附件不存在"));
        if (!fileAccessApi.isAttachedTo(fileId, ReportService.BUSINESS_TYPE, reportId)
                || link.getFileSha256() == null || !sameDigest(link.getFileSha256(), meta.sha256())) {
            throw BusinessException.conflict("报告附件摘要或业务绑定已失效");
        }
        return new BoundFile(link, meta);
    }

    private boolean sameDigest(String left, String right) {
        if (left == null || right == null) {
            return false;
        }
        return MessageDigest.isEqual(left.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII),
                right.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
    }

    private record BoundFile(ReportInputFile link, FileAccessApi.FileMeta meta) {
    }

    public record ReportFileContent(FileAccessApi.FileMeta file, String sha256, InputStream content) {
    }
}
