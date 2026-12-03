package com.hexiao.zhiyiyunhu.modules.aireport.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.IntegrationSubmission;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportInput;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportInputFile;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportReview;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportStatus;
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

/**
 * 报告业务状态机。
 *
 * 不变量：
 * 1. 输入版本不可变：提交后该 revision 的内容不再修改，补充资料一律新建 revision。
 * 2. 审核绑定 (revision, attempt, resultVersion)，任一不符即为错位，拒绝写入。
 * 3. 执行状态与审核状态分离，NEEDS_INPUT 与 NEEDS_MORE_INPUT 不共用字段。
 * 4. 审核结论不会修改护理计划，也不会被后续回调改写。
 */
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

    // ---------------- 创建与输入 ----------------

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

    /**
     * 保存当前饭稿输入。
     * 只有 DRAFT 或上一轮已终结（FAILED/NEEDS_INPUT/CANCELLED）才允许直接改当前版本；
     * 已有分析结果时不允许原地修改，必须通过要求补充资料创建新 revision。
     */
    @Transactional
    public void saveInput(CurrentUserView actor, Long reportId, SaveInputRequest req) {
        AiReport report = requireAccessible(actor, reportId);
        if (ReportStatus.Review.PENDING.equals(report.getReviewStatus())
                || ReportStatus.Review.CONFIRMED.equals(report.getReviewStatus())) {
            throw BusinessException.rule("当前版本已有分析结果，如需修改请由主管要求补充资料后重新分析");
        }
        if (!ReportStatus.Execution.TERMINAL.contains(report.getExecutionStatus())
                && !ReportStatus.Execution.DRAFT.equals(report.getExecutionStatus())) {
            throw BusinessException.rule("分析进行中，暂不能修改输入");
        }
        ReportInput input = currentInput(report);
        if (ReportInput.SUBMITTED.equals(input.getStatus())) {
            throw BusinessException.rule("已提交的输入版本不可修改，请创建新的输入版本");
        }
        applyInput(input, req, actor, req.fileIds());
    }

    /** 主管要求补充资料：新建 revision，旧输入与旧结果保留可追溯。 */
    @Transactional
    public int createRevision(CurrentUserView actor, Long reportId, SaveInputRequest req) {
        AiReport report = requireAccessible(actor, reportId);
        if (!ReportStatus.Review.NEEDS_MORE_INPUT.equals(report.getReviewStatus())
                && !ReportStatus.Execution.NEEDS_INPUT.equals(report.getExecutionStatus())) {
            throw BusinessException.rule("只有主管要求补充资料或 AI 无法读取输入时才能创建新版本");
        }
        return newRevision(report, actor, req);
    }

    private int newRevision(AiReport report, CurrentUserView actor, SaveInputRequest req) {
        int next = report.getCurrentRevision() + 1;
        ReportInput input = new ReportInput();
        input.setReportId(report.getId());
        input.setRevision(next);
        input.setStatus(ReportInput.DRAFT);
        input.setCreatedBy(actor.id());
        inputMapper.insert(input);

        report.setCurrentRevision(next);
        // 新一轮输入：执行回到 DRAFT，审核回到 NOT_READY；旧结果不被覆盖，仍可按版本查回
        report.setExecutionStatus(ReportStatus.Execution.DRAFT);
        report.setReviewStatus(ReportStatus.Review.NOT_READY);
        report.setCurrentResultVersion(0);
        report.setSummary(null);
        reportMapper.updateById(report);
        applyInput(input, req, actor, req.fileIds());
        return next;
    }

    private void applyInput(ReportInput input, SaveInputRequest req, CurrentUserView actor, List<Long> fileIds) {
        input.setManualText(req.manualText());
        input.setMetricsJson(writeMetrics(req.metrics()));
        inputMapper.updateById(input);

        // 绑定文件到本报告：只允许尚未绑定或已绑定到本报告的文件
        if (fileIds != null) {
            for (Long fileId : fileIds) {
                FileMeta meta = fileAccessApi.find(fileId)
                        .orElseThrow(() -> BusinessException.notFound("文件不存在：" + fileId));
                if ("ATTACHED".equals(meta.status()) && !fileAccessApi.isAttachedTo(fileId, BUSINESS_TYPE, input.getReportId())) {
                    throw BusinessException.conflict("文件已绑定到其他业务对象，不能复用");
                }
            }
            fileAccessApi.attach(BUSINESS_TYPE, input.getReportId(), fileIds);
            inputFileMapper.delete(Wrappers.<ReportInputFile>lambdaQuery().eq(ReportInputFile::getInputId, input.getId()));
            int order = 0;
            for (Long fileId : fileIds) {
                ReportInputFile link = new ReportInputFile();
                link.setInputId(input.getId());
                link.setFileId(fileId);
                link.setSortOrder(order++);
                inputFileMapper.insert(link);
            }
        }
    }

    // ---------------- 提交 ----------------

    /**
     * 提交分析：冻结当前输入版本、attempt+1、写 outbox。
     * 真正投递由调度器完成；审核状态在此刻回到 NOT_READY 是错误做法——结果尚未产生，
     * 但旧的审核结论仍然有效存在，故只在结果到达后才置 PENDING。
     */
    @Transactional
    public SubmitResponse submit(CurrentUserView actor, Long reportId) {
        AiReport report = requireAccessible(actor, reportId);
        if (ReportStatus.Review.PENDING.equals(report.getReviewStatus())) {
            throw BusinessException.rule("当前结果等待审核，不能重复提交；如需新版本请先由主管处理");
        }
        if (!ReportStatus.Execution.TERMINAL.contains(report.getExecutionStatus())
                && !ReportStatus.Execution.DRAFT.equals(report.getExecutionStatus())) {
            throw BusinessException.rule("分析进行中，请等待结果或先取消");
        }
        ReportInput input = currentInput(report);
        List<Long> fileIds = fileIdsOf(input.getId());
        boolean hasManual = input.getManualText() != null && !input.getManualText().isBlank();
        boolean hasMetrics = input.getMetricsJson() != null && !"[]".equals(input.getMetricsJson());
        if (fileIds.isEmpty() && !hasManual && !hasMetrics) {
            throw BusinessException.rule("报告没有任何输入内容，请上传文件或填写文字与指标");
        }
        // 校验文件确实属于本报告，防止提交时夹带他人文件
        if (!fileIds.isEmpty()) {
            fileAccessApi.requireAttached(BUSINESS_TYPE, report.getId(), fileIds);
        }

        int attempt = report.getCurrentAttempt() + 1;
        input.setStatus(ReportInput.SUBMITTED);
        input.setSubmittedAt(LocalDateTime.now(clock));
        inputMapper.updateById(input);

        report.setExecutionStatus(ReportStatus.Execution.SUBMITTING);
        report.setCurrentAttempt(attempt);
        report.setCurrentJobId(null);
        report.setSubmittedBy(actor.id());
        report.setSubmittedAt(LocalDateTime.now(clock));
        reportMapper.updateById(report);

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

    // ---------------- 审核 ----------------

    /**
     * 主管审核。绑定当前 (revision, attempt, resultVersion)：
     * 结果已被新一轮分析替换时，用旧版本结论提交会被拒绝，防止审核错位。
     */
    @Transactional
    public void review(CurrentUserView actor, Long reportId, String decision, String comment,
                       Integer expectedRevision, Integer expectedAttempt, Integer expectedResultVersion) {
        AiReport report = requireAccessible(actor, reportId);
        if (!ReportStatus.Review.PENDING.equals(report.getReviewStatus())) {
            throw BusinessException.rule("当前没有待审核的结果");
        }
        if (expectedRevision != null && !Objects.equals(expectedRevision, report.getCurrentRevision())) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, "报告的输入版本已更新，请刷新后重新审核");
        }
        if (expectedAttempt != null && !Objects.equals(expectedAttempt, report.getCurrentAttempt())) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, "分析尝试已更新，请刷新后重新审核");
        }
        if (expectedResultVersion != null && !Objects.equals(expectedResultVersion, report.getCurrentResultVersion())) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, "分析结果版本已更新，请刷新后重新审核");
        }
        if ("NEEDS_MORE_INPUT".equals(decision) && (comment == null || comment.isBlank())) {
            throw BusinessException.invalid("要求补充资料时必须说明需要补充的内容");
        }

        ReportReview review = new ReportReview();
        review.setReportId(reportId);
        review.setInputRevision(report.getCurrentRevision());
        review.setAttempt(report.getCurrentAttempt());
        review.setResultVersion(report.getCurrentResultVersion());
        review.setDecision(decision);
        review.setComment(comment);
        review.setReviewerId(actor.id());
        reviewMapper.insert(review);

        report.setReviewStatus(switch (decision) {
            case "CONFIRMED" -> ReportStatus.Review.CONFIRMED;
            case "REJECTED" -> ReportStatus.Review.REJECTED;
            case "NEEDS_MORE_INPUT" -> ReportStatus.Review.NEEDS_MORE_INPUT;
            default -> throw BusinessException.invalid("不支持的审核结论：" + decision);
        });
        reportMapper.updateById(report);
        // 审核结论不修改护理计划；是否调整由主管在护理计划模块单独操作
    }

    // ---------------- 查询 ----------------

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
        List<ReviewView> reviews = reviewMapper.selectList(Wrappers.<ReportReview>lambdaQuery()
                        .eq(ReportReview::getReportId, reportId).orderByDesc(ReportReview::getId))
                .stream().map(r -> new ReviewView(r.getDecision(), r.getComment(),
                        identityApi.findUser(r.getReviewerId()).map(CurrentUserView::displayName).orElse("已删除账号"),
                        r.getCreatedAt() == null ? null : r.getCreatedAt().format(TS),
                        r.getInputRevision(), r.getAttempt(), r.getResultVersion()))
                .toList();
        var resident = residentMapper.selectById(report.getResidentId());
        return new ReportView(report.getId(), report.getResidentId(), resident == null ? null : resident.getName(),
                report.getTitle(), report.getCurrentRevision(), report.getExecutionStatus(), report.getReviewStatus(),
                report.getCurrentAttempt(), report.getCurrentResultVersion(), report.getSummary(),
                report.getSubmittedAt() == null ? null : report.getSubmittedAt().format(TS),
                report.getVersion(), inputView, reviews);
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

    List<Long> fileIdsOf(Long inputId) {
        return inputFileMapper.selectList(Wrappers.<ReportInputFile>lambdaQuery()
                        .eq(ReportInputFile::getInputId, inputId).orderByAsc(ReportInputFile::getSortOrder))
                .stream().map(ReportInputFile::getFileId).toList();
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

    @SuppressWarnings("unused")
    private List<MetricInput> readMetrics(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }
}
