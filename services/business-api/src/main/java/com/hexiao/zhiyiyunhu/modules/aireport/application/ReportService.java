package com.hexiao.zhiyiyunhu.modules.aireport.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.IntegrationSubmission;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportInput;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportInputFile;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportReview;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportStatus;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.CancelResponse;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.CreateReportRequest;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.FileView;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.InputView;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.MetricInput;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.ReportListItem;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.ReportView;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.ReviewView;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.SaveInputRequest;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.SubmitResponse;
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
import com.hexiao.zhiyiyunhu.shared.PageResult;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 报告业务状态机；输入不可变，执行与审核使用两条独立状态轴。 */
@Service
public class ReportService {

    public static final String BUSINESS_TYPE = "REPORT";
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final AiReportMapper reportMapper;
    private final ReportInputMapper inputMapper;
    private final ReportInputFileMapper inputFileMapper;
    private final ReportReviewMapper reviewMapper;
    private final IntegrationSubmissionMapper submissionMapper;
    private final FileAccessApi fileAccessApi;
    private final ResidentAccessApi accessApi;
    private final ResidentMapper residentMapper;
    private final IdentityApi identityApi;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ReportService(AiReportMapper reportMapper, ReportInputMapper inputMapper,
                         ReportInputFileMapper inputFileMapper, ReportReviewMapper reviewMapper,
                         IntegrationSubmissionMapper submissionMapper, FileAccessApi fileAccessApi,
                         ResidentAccessApi accessApi, ResidentMapper residentMapper,
                         IdentityApi identityApi, ObjectMapper objectMapper, Clock clock) {
        this.reportMapper = reportMapper;
        this.inputMapper = inputMapper;
        this.inputFileMapper = inputFileMapper;
        this.reviewMapper = reviewMapper;
        this.submissionMapper = submissionMapper;
        this.fileAccessApi = fileAccessApi;
        this.accessApi = accessApi;
        this.residentMapper = residentMapper;
        this.identityApi = identityApi;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    // ---------------- 创建与不可变输入 ----------------

    @Transactional
    public Long create(CurrentUserView actor, CreateReportRequest req) {
        requireResident(actor, req.residentId());
        AiReport report = new AiReport();
        report.setResidentId(req.residentId());
        report.setTitle(req.title().trim());
        report.setCurrentRevision(1);
        report.setExecutionStatus(ReportStatus.Execution.DRAFT);
        report.setReviewStatus(ReportStatus.Review.NOT_READY);
        report.setCurrentAttempt(0);
        report.setCurrentResultVersion(0);
        report.setCreatedBy(actor.id());
        reportMapper.insert(report);

        ReportInput input = new ReportInput();
        input.setReportId(report.getId());
        input.setRevision(1);
        input.setStatus(ReportInput.DRAFT);
        input.setCreatedBy(actor.id());
        inputMapper.insert(input);
        return report.getId();
    }

    @Transactional
    public void saveInput(CurrentUserView actor, Long reportId, SaveInputRequest req) {
        AiReport report = requireAccessible(actor, reportId);
        ReportInput input = currentInput(report);
        if (!ReportStatus.Execution.DRAFT.equals(report.getExecutionStatus())
                || !ReportInput.DRAFT.equals(input.getStatus())) {
            throw BusinessException.rule("只有未提交的 DRAFT 输入可以修改，已提交内容请通过新版本补充");
        }
        applyInput(input, req, actor, req.fileIds());
    }

    /** NEEDS_INPUT 与指定审核结论都必须通过显式 revisions 进入新草稿。 */
    @Transactional
    public int createRevision(CurrentUserView actor, Long reportId, SaveInputRequest req) {
        AiReport report = requireAccessible(actor, reportId);
        boolean allowed = ReportStatus.Execution.NEEDS_INPUT.equals(report.getExecutionStatus())
                || ReportStatus.Review.NEEDS_MORE_INPUT.equals(report.getReviewStatus())
                || ReportStatus.Review.REJECTED.equals(report.getReviewStatus())
                || ReportStatus.Review.CONFIRMED.equals(report.getReviewStatus());
        if (!allowed) {
            throw BusinessException.rule("当前状态不能创建修订；执行失败或已取消请使用 retry，其余状态请先完成本轮流程");
        }

        int next = report.getCurrentRevision() + 1;
        ReportInput input = new ReportInput();
        input.setReportId(report.getId());
        input.setRevision(next);
        input.setStatus(ReportInput.DRAFT);
        input.setCreatedBy(actor.id());
        inputMapper.insert(input);

        report.setCurrentRevision(next);
        report.setExecutionStatus(ReportStatus.Execution.DRAFT);
        report.setReviewStatus(ReportStatus.Review.NOT_READY);
        report.setCurrentAttempt(0);
        report.setCurrentJobId(null);
        report.setCurrentResultVersion(0);
        report.setCurrentResultRef(null);
        report.setSummary(null);
        report.setSubmittedBy(null);
        report.setSubmittedAt(null);
        updateReportOrConflict(report, "报告已被其他操作更新，请刷新后创建修订");
        applyInput(input, req, actor, req.fileIds());
        return next;
    }

    private void applyInput(ReportInput input, SaveInputRequest req, CurrentUserView actor, List<Long> fileIds) {
        input.setManualText(req.manualText());
        input.setMetricsJson(writeMetrics(req.metrics()));
        inputMapper.updateById(input);

        if (fileIds != null) {
            for (Long fileId : fileIds) {
                FileMeta meta = fileAccessApi.find(fileId)
                        .orElseThrow(() -> BusinessException.notFound("文件不存在：" + fileId));
                if ("ATTACHED".equals(meta.status())
                        && !fileAccessApi.isAttachedTo(fileId, BUSINESS_TYPE, input.getReportId())) {
                    throw BusinessException.conflict("文件已绑定到其他业务对象，不能复用");
                }
            }
            fileAccessApi.attach(actor.id(), "REPORT_INPUT", BUSINESS_TYPE, input.getReportId(), fileIds);
            inputFileMapper.delete(Wrappers.<ReportInputFile>lambdaQuery()
                    .eq(ReportInputFile::getInputId, input.getId()));
            int order = 0;
            for (Long fileId : fileIds) {
                ReportInputFile link = new ReportInputFile();
                link.setInputId(input.getId());
                link.setFileId(fileId);
                FileMeta meta = fileAccessApi.find(fileId)
                        .orElseThrow(() -> BusinessException.notFound("文件不存在：" + fileId));
                if (meta.sha256() == null || !meta.sha256().matches("^[0-9a-fA-F]{64}$")) {
                    throw BusinessException.rule("附件缺少完整性摘要，请重新上传");
                }
                link.setFileSha256(meta.sha256().toLowerCase(java.util.Locale.ROOT));
                link.setSortOrder(order++);
                inputFileMapper.insert(link);
            }
        }
    }

    // ---------------- 提交、重试与取消 ----------------

    /** 仅未提交的 DRAFT 可 submit；失败后的同输入重跑必须走 retry。 */
    @Transactional
    public SubmitResponse submit(CurrentUserView actor, Long reportId) {
        AiReport report = requireAccessible(actor, reportId);
        ReportInput input = currentInput(report);
        if (!ReportStatus.Execution.DRAFT.equals(report.getExecutionStatus())
                || !ReportInput.DRAFT.equals(input.getStatus())) {
            throw BusinessException.rule("submit 只接受未提交的 DRAFT；失败或取消请使用 retry，补充输入请创建修订");
        }
        return startAttempt(report, input, actor, true);
    }

    /** 仅 FAILED/CANCELLED 可 retry，复用同一 SUBMITTED 输入并创建新 attempt。 */
    @Transactional
    public SubmitResponse retry(CurrentUserView actor, Long reportId) {
        AiReport report = requireAccessible(actor, reportId);
        if (!ReportStatus.Execution.FAILED.equals(report.getExecutionStatus())
                && !ReportStatus.Execution.CANCELLED.equals(report.getExecutionStatus())) {
            throw BusinessException.rule("只有 FAILED 或 CANCELLED 可以重试；其他状态请按修订或审核流程处理");
        }
        ReportInput input = currentInput(report);
        if (!ReportInput.SUBMITTED.equals(input.getStatus())) {
            throw BusinessException.rule("重试必须复用已冻结的输入版本");
        }
        return startAttempt(report, input, actor, false);
    }

    private SubmitResponse startAttempt(AiReport report, ReportInput input,
                                        CurrentUserView actor, boolean freezeInput) {
        List<Long> fileIds = fileIdsOf(input.getId());
        boolean hasManual = input.getManualText() != null && !input.getManualText().isBlank();
        boolean hasMetrics = input.getMetricsJson() != null && !"[]".equals(input.getMetricsJson());
        if (fileIds.isEmpty() && !hasManual && !hasMetrics) {
            throw BusinessException.rule("报告没有任何输入内容，请上传文件或填写文字与指标");
        }
        if (!fileIds.isEmpty()) {
            fileDescriptorsOf(report.getId(), input.getId());
        }

        int attempt = report.getCurrentAttempt() + 1;
        if (freezeInput) {
            input.setStatus(ReportInput.SUBMITTED);
            input.setSubmittedAt(LocalDateTime.now(clock));
            if (inputMapper.updateById(input) != 1) {
                throw new BusinessException(ErrorCode.VERSION_CONFLICT, "输入已被其他操作更新，请刷新后重试");
            }
        }

        report.setExecutionStatus(ReportStatus.Execution.SUBMITTING);
        report.setReviewStatus(ReportStatus.Review.NOT_READY);
        report.setCurrentAttempt(attempt);
        report.setCurrentJobId(null);
        report.setCurrentResultVersion(0);
        report.setCurrentResultRef(null);
        report.setSummary(null);
        report.setSubmittedBy(actor.id());
        report.setSubmittedAt(LocalDateTime.now(clock));
        updateReportOrConflict(report, "报告已被其他操作更新，请刷新后提交");

        IntegrationSubmission submission = new IntegrationSubmission();
        submission.setSubmissionType("REPORT_ANALYSIS");
        submission.setBusinessId(report.getId());
        submission.setIdempotencyKey("report:" + report.getId() + ":r" + report.getCurrentRevision() + ":a" + attempt);
        submission.setInputRevision(report.getCurrentRevision());
        submission.setAttempt(attempt);
        submission.setStatus(IntegrationSubmission.PENDING);
        submission.setAttemptCount(0);
        submissionMapper.insert(submission);
        return new SubmitResponse(report.getId(), report.getCurrentRevision(), attempt,
                ReportStatus.Execution.SUBMITTING);
    }

    /** 本地取消先提交；控制器在事务返回后再尽力通知 AI，远端失败不会恢复执行状态。 */
    @Transactional
    public CancelResponse cancel(CurrentUserView actor, Long reportId) {
        AiReport report = requireAccessible(actor, reportId);
        if (!List.of(ReportStatus.Execution.SUBMITTING, ReportStatus.Execution.QUEUED,
                ReportStatus.Execution.RUNNING).contains(report.getExecutionStatus())) {
            throw BusinessException.rule("只有提交中、排队中或分析中的报告可以取消");
        }
        report.setExecutionStatus(ReportStatus.Execution.CANCELLED);
        report.setReviewStatus(ReportStatus.Review.NOT_READY);
        updateReportOrConflict(report, "报告状态已变化，请刷新后重试");

        // 使尚未投递或投递中的当前 outbox 立即终止；旧 owner 的 finalize 会因租约/版本不符失败。
        submissionMapper.update(null, Wrappers.<IntegrationSubmission>lambdaUpdate()
                .eq(IntegrationSubmission::getBusinessId, reportId)
                .eq(IntegrationSubmission::getInputRevision, report.getCurrentRevision())
                .eq(IntegrationSubmission::getAttempt, report.getCurrentAttempt())
                .in(IntegrationSubmission::getStatus, IntegrationSubmission.PENDING,
                        IntegrationSubmission.RETRY_WAIT, IntegrationSubmission.DELIVERING)
                .set(IntegrationSubmission::getStatus, IntegrationSubmission.EXHAUSTED)
                .set(IntegrationSubmission::getLastError, "用户已取消本轮分析")
                .set(IntegrationSubmission::getNextRetryAt, null)
                .set(IntegrationSubmission::getLeaseOwner, null)
                .set(IntegrationSubmission::getLeaseExpiresAt, null)
                .setSql("version = version + 1"));
        return new CancelResponse(reportId, report.getCurrentRevision(), report.getCurrentAttempt(),
                ReportStatus.Execution.CANCELLED, report.getCurrentJobId());
    }

    // ---------------- 审核 ----------------

    @Transactional
    public void review(CurrentUserView actor, Long reportId, String decision, String comment,
                       Integer expectedRevision, Integer expectedAttempt,
                       Integer expectedResultVersion, Integer expectedVersion) {
        AiReport report = requireAccessible(actor, reportId);
        if (expectedRevision == null || expectedAttempt == null
                || expectedResultVersion == null || expectedVersion == null) {
            throw BusinessException.invalid(
                    "expectedRevision、expectedAttempt、expectedResultVersion、expectedVersion 均为必填");
        }
        if (!ReportStatus.Review.PENDING.equals(report.getReviewStatus())) {
            throw BusinessException.rule("当前没有待审核的结果");
        }
        if (!Objects.equals(expectedRevision, report.getCurrentRevision())) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, "报告的输入版本已更新，请刷新后重新审核");
        }
        if (!Objects.equals(expectedAttempt, report.getCurrentAttempt())) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, "分析尝试已更新，请刷新后重新审核");
        }
        if (!Objects.equals(expectedResultVersion, report.getCurrentResultVersion())) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, "分析结果版本已更新，请刷新后重新审核");
        }
        if (!Objects.equals(expectedVersion, report.getVersion())) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, "报告已被其他操作更新，请刷新后重新审核");
        }
        if ("NEEDS_MORE_INPUT".equals(decision) && (comment == null || comment.isBlank())) {
            throw BusinessException.invalid("要求补充资料时必须说明需要补充的内容");
        }

        String nextReviewStatus = switch (decision) {
            case "CONFIRMED" -> ReportStatus.Review.CONFIRMED;
            case "REJECTED" -> ReportStatus.Review.REJECTED;
            case "NEEDS_MORE_INPUT" -> ReportStatus.Review.NEEDS_MORE_INPUT;
            default -> throw BusinessException.invalid("不支持的审核结论：" + decision);
        };
        report.setReviewStatus(nextReviewStatus);
        // 先做乐观锁更新，再追加历史；即使绕过 Spring 代理的直接调用也不会在 0 行时留下审核记录。
        updateReportOrConflict(report, "审核时报告已被其他操作更新，未保存审核结论");

        ReportReview review = new ReportReview();
        review.setReportId(reportId);
        review.setInputRevision(report.getCurrentRevision());
        review.setAttempt(report.getCurrentAttempt());
        review.setResultVersion(report.getCurrentResultVersion());
        review.setDecision(decision);
        review.setComment(comment);
        review.setReviewerId(actor.id());
        reviewMapper.insert(review);
        // 审核结论不修改护理计划。
    }

    private void updateReportOrConflict(AiReport report, String message) {
        if (reportMapper.updateById(report) != 1) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, message);
        }
    }

    // ---------------- 查询与老人数据范围 ----------------

    public PageResult<ReportListItem> list(CurrentUserView actor, Long residentId, String reviewStatus,
                                           long page, long size) {
        List<Long> scope = accessApi.scopedResidentIds(actor.id(), actor.isSupervisor());
        var query = Wrappers.<AiReport>lambdaQuery()
                .eq(residentId != null, AiReport::getResidentId, residentId)
                .eq(reviewStatus != null && !reviewStatus.isBlank(), AiReport::getReviewStatus, reviewStatus)
                .orderByDesc(AiReport::getId);
        if (scope != null) {
            if (scope.isEmpty()) return PageResult.of(List.of(), page, size, 0);
            query.in(AiReport::getResidentId, scope);
        }
        Page<AiReport> result = reportMapper.selectPage(new Page<>(page, size), query);
        List<ReportListItem> items = result.getRecords().stream().map(r -> {
            var resident = residentMapper.selectById(r.getResidentId());
            return new ReportListItem(r.getId(), r.getResidentId(), resident == null ? null : resident.getName(),
                    r.getTitle(), r.getExecutionStatus(), r.getReviewStatus(), r.getCurrentRevision(),
                    r.getUpdatedAt() == null ? null : r.getUpdatedAt().format(TS));
        }).toList();
        return PageResult.of(items, page, size, result.getTotal());
    }

    public ReportView get(CurrentUserView actor, Long reportId) {
        AiReport report = requireAccessible(actor, reportId);
        ReportInput input = currentInput(report);
        List<FileView> files = filesOf(input.getId());
        InputView inputView = new InputView(input.getRevision(), input.getStatus(), input.getManualText(),
                files, ReportInput.SUBMITTED.equals(input.getStatus()));
        var resident = residentMapper.selectById(report.getResidentId());
        return new ReportView(report.getId(), report.getResidentId(), resident == null ? null : resident.getName(),
                report.getTitle(), report.getCurrentRevision(), report.getExecutionStatus(), report.getReviewStatus(),
                report.getCurrentAttempt(), report.getCurrentResultVersion(), report.getSummary(),
                report.getSubmittedAt() == null ? null : report.getSubmittedAt().format(TS),
                report.getVersion(), inputView, reviewViews(reportId));
    }

    public List<ReviewView> reviews(CurrentUserView actor, Long reportId) {
        requireAccessible(actor, reportId);
        return reviewViews(reportId);
    }

    private List<ReviewView> reviewViews(Long reportId) {
        return reviewMapper.selectList(Wrappers.<ReportReview>lambdaQuery()
                        .eq(ReportReview::getReportId, reportId).orderByDesc(ReportReview::getId))
                .stream().map(r -> new ReviewView(r.getDecision(), r.getComment(),
                        identityApi.findUser(r.getReviewerId()).map(CurrentUserView::displayName).orElse("已删除账号"),
                        r.getCreatedAt() == null ? null : r.getCreatedAt().format(TS),
                        r.getInputRevision(), r.getAttempt(), r.getResultVersion()))
                .toList();
    }

    public AiReport requireAccessible(CurrentUserView actor, Long reportId) {
        AiReport report = reportMapper.selectById(reportId);
        if (report == null || !accessApi.canAccess(actor.id(), actor.isSupervisor(), report.getResidentId())) {
            throw BusinessException.notFound("报告不存在或无权访问");
        }
        return report;
    }

    private void requireResident(CurrentUserView actor, Long residentId) {
        if (!accessApi.canAccess(actor.id(), actor.isSupervisor(), residentId)) {
            throw BusinessException.notFound("老人档案不存在或无权访问");
        }
        var resident = residentMapper.selectById(residentId);
        if (resident == null) {
            throw BusinessException.notFound("老人档案不存在");
        }
    }

    ReportInput currentInput(AiReport report) {
        ReportInput input = inputMapper.selectOne(Wrappers.<ReportInput>lambdaQuery()
                .eq(ReportInput::getReportId, report.getId())
                .eq(ReportInput::getRevision, report.getCurrentRevision())
                .last("LIMIT 1"));
        if (input == null) {
            throw new IllegalStateException("报告缺少当前输入版本，数据不一致");
        }
        return input;
    }

    List<ReportInputFile> inputFilesOf(Long inputId) {
        return inputFileMapper.selectList(Wrappers.<ReportInputFile>lambdaQuery()
                .eq(ReportInputFile::getInputId, inputId).orderByAsc(ReportInputFile::getSortOrder));
    }

    List<Long> fileIdsOf(Long inputId) {
        return inputFilesOf(inputId).stream().map(ReportInputFile::getFileId).toList();
    }

    List<ReportSubmissionPort.FileDescriptor> fileDescriptorsOf(Long reportId, Long inputId) {
        List<ReportSubmissionPort.FileDescriptor> descriptors = new ArrayList<>();
        for (ReportInputFile link : inputFilesOf(inputId)) {
            FileMeta meta = fileAccessApi.find(link.getFileId())
                    .orElseThrow(() -> BusinessException.notFound("报告附件不存在"));
            if (!fileAccessApi.isAttachedTo(link.getFileId(), BUSINESS_TYPE, reportId)) {
                throw BusinessException.conflict("报告附件的业务绑定已失效");
            }
            if (link.getFileSha256() == null || meta.sha256() == null
                    || !link.getFileSha256().equalsIgnoreCase(meta.sha256())) {
                throw BusinessException.conflict("报告附件摘要与不可变输入版本不一致");
            }
            descriptors.add(new ReportSubmissionPort.FileDescriptor(
                    meta.id(), meta.originalName(), meta.contentType(), meta.sizeBytes(),
                    link.getFileSha256().toLowerCase(java.util.Locale.ROOT)));
        }
        return List.copyOf(descriptors);
    }

    private List<FileView> filesOf(Long inputId) {
        List<FileView> result = new ArrayList<>();
        for (Long fileId : fileIdsOf(inputId)) {
            fileAccessApi.find(fileId).ifPresent(f -> result.add(
                    new FileView(f.id(), f.originalName(), f.contentType(), f.sizeBytes())));
        }
        return result;
    }

    private String writeMetrics(List<MetricInput> metrics) {
        if (metrics == null || metrics.isEmpty()) {
            return "[]";
        }
        try {
            return objectMapper.writeValueAsString(metrics);
        } catch (Exception e) {
            throw BusinessException.invalid("指标序列化失败");
        }
    }
}
