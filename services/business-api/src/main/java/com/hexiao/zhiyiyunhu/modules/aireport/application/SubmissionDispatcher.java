package com.hexiao.zhiyiyunhu.modules.aireport.application;

import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.IntegrationSubmission;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportStatus;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.AiReportMapper;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Outbox 投递器。claim/finalize 分别在短事务中完成，AI HTTP 调用不持有数据库事务。
 * 重试始终沿用同一 idempotencyKey；旧 revision/attempt 会被终止而不是无限重试。
 */
@Component
public class SubmissionDispatcher {

    private static final Logger log = LoggerFactory.getLogger(SubmissionDispatcher.class);
    private static final int MAX_ATTEMPTS = 8;
    private static final int BATCH = 5;
    private static final String INSTANCE_ID = UUID.randomUUID().toString();

    private final SubmissionStateService states;
    private final AiReportMapper reportMapper;
    private final ReportService reportService;
    private final ReportSubmissionPort submissionPort;

    public SubmissionDispatcher(SubmissionStateService states, AiReportMapper reportMapper,
                                ReportService reportService, ReportSubmissionPort submissionPort) {
        this.states = states;
        this.reportMapper = reportMapper;
        this.reportService = reportService;
        this.submissionPort = submissionPort;
    }

    @Scheduled(fixedDelayString = "${zyyh.report.dispatch-interval-ms:5000}", initialDelay = 5000)
    public void dispatchPending() {
        // dispatchOne 不再依赖 this 自调用开启事务；事务由独立 SubmissionStateService 提供。
        for (IntegrationSubmission candidate : states.findCandidates(BATCH)) {
            dispatchOne(candidate);
        }
    }

    public void dispatchOne(IntegrationSubmission candidate) {
        String owner = INSTANCE_ID + ":" + UUID.randomUUID();
        IntegrationSubmission claim = states.claim(candidate, owner);
        if (claim == null) {
            return;
        }

        AiReport report;
        try {
            report = reportMapper.selectById(claim.getBusinessId());
            if (!isCurrent(report, claim) || ReportStatus.Execution.CANCELLED.equals(report.getExecutionStatus())
                    || ReportStatus.Execution.DRAFT.equals(report.getExecutionStatus())) {
                states.discard(claim, owner, "提交已取消或报告版本已推进，不再投递");
                return;
            }
            if (!ReportStatus.Execution.SUBMITTING.equals(report.getExecutionStatus())) {
                // 可能上次已受理，但 Java 在 finalize 前重启。优先采用回调/对账已记录的 jobId。
                if (report.getCurrentJobId() != null && !report.getCurrentJobId().isBlank()) {
                    states.delivered(claim, owner, report.getCurrentJobId());
                } else {
                    states.discard(claim, owner, "报告已离开提交状态，不再重复投递");
                }
                return;
            }

            var input = reportService.currentInput(report);
            var payload = new ReportSubmissionPort.SubmissionPayload(
                    report.getId(), claim.getInputRevision(), claim.getAttempt(), claim.getIdempotencyKey(),
                    input.getManualText(), reportService.fileDescriptorsOf(report.getId(), input.getId()),
                    input.getMetricsJson());

            // 关键边界：此处没有 @Transactional，也不在 SubmissionStateService 的事务方法内。
            String jobId = submissionPort.submit(payload);
            if (!states.delivered(claim, owner, jobId)) {
                log.info("提交租约已被其他执行者接管 submissionId={}", claim.getId());
            }
        } catch (Exception e) {
            boolean finalized = states.failed(claim, owner, truncate(e.getMessage()), MAX_ATTEMPTS);
            if (finalized) {
                log.warn("报告提交失败 submissionId={} nextAttempt={}", claim.getId(),
                        (claim.getAttemptCount() == null ? 0 : claim.getAttemptCount()) + 1, e);
            }
        }
    }

    private boolean isCurrent(AiReport report, IntegrationSubmission submission) {
        return report != null
                && submission.getInputRevision().equals(report.getCurrentRevision())
                && submission.getAttempt().equals(report.getCurrentAttempt());
    }

    private String truncate(String message) {
        if (message == null) return "AI 服务投递失败";
        return message.length() > 480 ? message.substring(0, 480) : message;
    }
}
