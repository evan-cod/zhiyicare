package com.hexiao.zhiyiyunhu.modules.aireport.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.IntegrationSubmission;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportStatus;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.AiReportMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.IntegrationSubmissionMapper;
import com.hexiao.zhiyiyunhu.modules.resident.infrastructure.ResidentMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 提交调度器：从 outbox 取出待投递记录并调用 AI 服务。
 *
 * - 提交与业务写入同一事务，投递失败只影响 outbox 状态，不会让报告写入回滚。
 * - 用条件更新领取，多实例并发扫描不会重复无界发送。
 * - 重试沿用同一 idempotencyKey，AI 侧据此去重，不会产生第二个作业。
 * - 成功后才把 execution 从 SUBMITTING 推进到 QUEUED。
 */
@Component
public class SubmissionDispatcher {

    private static final Logger log = LoggerFactory.getLogger(SubmissionDispatcher.class);
    private static final int MAX_ATTEMPTS = 8;
    private static final int BATCH = 5;

    private final IntegrationSubmissionMapper submissionMapper;
    private final AiReportMapper reportMapper;
    private final ResidentMapper residentMapper;
    private final ReportService reportService;
    private final ReportSubmissionPort submissionPort;
    private final Clock clock;

    public SubmissionDispatcher(IntegrationSubmissionMapper submissionMapper, AiReportMapper reportMapper,
                                ResidentMapper residentMapper, ReportService reportService,
                                ReportSubmissionPort submissionPort, Clock clock) {
        this.submissionMapper = submissionMapper;
        this.reportMapper = reportMapper;
        this.residentMapper = residentMapper;
        this.reportService = reportService;
        this.submissionPort = submissionPort;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${zyyh.report.dispatch-interval-ms:5000}", initialDelay = 5000)
    public void dispatchPending() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<IntegrationSubmission> pending = submissionMapper.selectList(Wrappers.<IntegrationSubmission>lambdaQuery()
                .in(IntegrationSubmission::getStatus, IntegrationSubmission.PENDING, IntegrationSubmission.RETRY_WAIT)
                .and(w -> w.isNull(IntegrationSubmission::getNextRetryAt)
                        .or().le(IntegrationSubmission::getNextRetryAt, now))
                .orderByAsc(IntegrationSubmission::getId)
                .last("LIMIT " + BATCH));
        pending.forEach(this::dispatchOne);
    }

    @Transactional
    public void dispatchOne(IntegrationSubmission submission) {
        // 条件领取：只有仍在待投递状态才更新成功
        LocalDateTime now = LocalDateTime.now(clock);
        int claimed = submissionMapper.update(null, Wrappers.<IntegrationSubmission>lambdaUpdate()
                .eq(IntegrationSubmission::getId, submission.getId())
                .in(IntegrationSubmission::getStatus, IntegrationSubmission.PENDING, IntegrationSubmission.RETRY_WAIT)
                .set(IntegrationSubmission::getStatus, IntegrationSubmission.DELIVERING)
                .set(IntegrationSubmission::getNextRetryAt, null));
        if (claimed == 0) {
            return;
        }

        AiReport report = reportMapper.selectById(submission.getBusinessId());
        if (report == null
                || !submission.getInputRevision().equals(report.getCurrentRevision())
                || !submission.getAttempt().equals(report.getCurrentAttempt())) {
            // 业务已推进到新版本，这条旧提交作废
            submission.setStatus(IntegrationSubmission.RETRY_WAIT);
            submission.setNextRetryAt(now.plusMinutes(10));
            submission.setLastError("提交与当前报告版本不匹配，已跳过");
            submissionMapper.updateById(submission);
            return;
        }

        var resident = residentMapper.selectById(report.getResidentId());
        var input = reportService.currentInput(report);
        var payload = new ReportSubmissionPort.SubmissionPayload(
                report.getId(), submission.getInputRevision(), submission.getAttempt(),
                submission.getIdempotencyKey(),
                resident == null ? null : resident.getName(),
                resident == null ? null : resident.getResidentNo(),
                input.getManualText(), reportService.fileIdsOf(input.getId()), input.getMetricsJson());

        try {
            String jobId = submissionPort.submit(payload);
            submission.setStatus(IntegrationSubmission.DELIVERED);
            submission.setJobId(jobId);
            submission.setAttemptCount(submission.getAttemptCount() + 1);
            submission.setLastError(null);
            submissionMapper.updateById(submission);

            if (ReportStatus.Execution.SUBMITTING.equals(report.getExecutionStatus())) {
                report.setExecutionStatus(ReportStatus.Execution.QUEUED);
                report.setCurrentJobId(jobId);
                reportMapper.updateById(report);
            }
        } catch (Exception e) {
            int count = submission.getAttemptCount() + 1;
            submission.setAttemptCount(count);
            submission.setLastError(truncate(e.getMessage()));
            if (count >= MAX_ATTEMPTS) {
                submission.setStatus(IntegrationSubmission.EXHAUSTED);
                report.setExecutionStatus(ReportStatus.Execution.FAILED);
                reportMapper.updateById(report);
            } else {
                // 指数退避，上限 5 分钟
                long delaySeconds = Math.min(300, 5L * (1L << Math.min(count, 6)));
                submission.setStatus(IntegrationSubmission.RETRY_WAIT);
                submission.setNextRetryAt(LocalDateTime.now(clock).plusSeconds(delaySeconds));
            }
            submissionMapper.updateById(submission);
            log.warn("报告提交失败 submissionId={} attempt={}", submission.getId(), count, e);
        }
    }

    private String truncate(String message) {
        if (message == null) return null;
        return message.length() > 480 ? message.substring(0, 480) : message;
    }
}
