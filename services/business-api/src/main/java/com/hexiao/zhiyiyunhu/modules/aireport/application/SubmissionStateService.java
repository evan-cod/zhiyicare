package com.hexiao.zhiyiyunhu.modules.aireport.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.IntegrationSubmission;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportStatus;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.AiReportMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.IntegrationSubmissionMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Outbox 的短事务边界。HTTP 调用由 {@link SubmissionDispatcher} 放在这些方法之外。
 * leaseOwner + version 同时作为 fencing 条件，迟到的旧执行者不能结束新执行者的投递。
 */
@Service
public class SubmissionStateService {

    private static final long LEASE_SECONDS = 180;

    private final IntegrationSubmissionMapper submissionMapper;
    private final AiReportMapper reportMapper;
    private final Clock clock;

    public SubmissionStateService(IntegrationSubmissionMapper submissionMapper,
                                  AiReportMapper reportMapper, Clock clock) {
        this.submissionMapper = submissionMapper;
        this.reportMapper = reportMapper;
        this.clock = clock;
    }

    /** 只读扫描；最终可领取性由 claim 的条件更新再次保证。 */
    public List<IntegrationSubmission> findCandidates(int limit) {
        LocalDateTime now = LocalDateTime.now(clock);
        return submissionMapper.selectList(Wrappers.<IntegrationSubmission>lambdaQuery()
                .and(w -> w
                        .and(p -> p.in(IntegrationSubmission::getStatus,
                                        IntegrationSubmission.PENDING, IntegrationSubmission.RETRY_WAIT)
                                .and(r -> r.isNull(IntegrationSubmission::getNextRetryAt)
                                        .or().le(IntegrationSubmission::getNextRetryAt, now)))
                        .or(d -> d.eq(IntegrationSubmission::getStatus, IntegrationSubmission.DELIVERING)
                                .and(r -> r.isNull(IntegrationSubmission::getLeaseExpiresAt)
                                        .or().le(IntegrationSubmission::getLeaseExpiresAt, now))))
                .orderByAsc(IntegrationSubmission::getId)
                .last("LIMIT " + Math.max(1, Math.min(limit, 100))));
    }

    @Transactional
    public IntegrationSubmission claim(IntegrationSubmission candidate, String owner) {
        LocalDateTime now = LocalDateTime.now(clock);
        var update = Wrappers.<IntegrationSubmission>lambdaUpdate()
                .eq(IntegrationSubmission::getId, candidate.getId())
                .eq(candidate.getVersion() != null, IntegrationSubmission::getVersion, candidate.getVersion())
                .and(w -> w
                        .and(p -> p.in(IntegrationSubmission::getStatus,
                                        IntegrationSubmission.PENDING, IntegrationSubmission.RETRY_WAIT)
                                .and(r -> r.isNull(IntegrationSubmission::getNextRetryAt)
                                        .or().le(IntegrationSubmission::getNextRetryAt, now)))
                        .or(d -> d.eq(IntegrationSubmission::getStatus, IntegrationSubmission.DELIVERING)
                                .and(r -> r.isNull(IntegrationSubmission::getLeaseExpiresAt)
                                        .or().le(IntegrationSubmission::getLeaseExpiresAt, now))))
                .set(IntegrationSubmission::getStatus, IntegrationSubmission.DELIVERING)
                .set(IntegrationSubmission::getLeaseOwner, owner)
                .set(IntegrationSubmission::getLeaseExpiresAt, now.plusSeconds(LEASE_SECONDS))
                .set(IntegrationSubmission::getNextRetryAt, null)
                .set(IntegrationSubmission::getLastError, null)
                .setSql("version = version + 1");
        if (submissionMapper.update(null, update) != 1) {
            return null;
        }
        return submissionMapper.selectById(candidate.getId());
    }

    @Transactional
    public boolean delivered(IntegrationSubmission claim, String owner, String jobId) {
        int updated = finalizeUpdate(claim, owner, IntegrationSubmission.DELIVERED, null, null, jobId);
        if (updated != 1) {
            return false;
        }
        // AI 已受理的事实不能因 Java 的并发更新冲突而回滚。只推进仍属于本轮的 SUBMITTING 报告。
        reportMapper.update(null, Wrappers.<AiReport>lambdaUpdate()
                .eq(AiReport::getId, claim.getBusinessId())
                .eq(AiReport::getCurrentRevision, claim.getInputRevision())
                .eq(AiReport::getCurrentAttempt, claim.getAttempt())
                .eq(AiReport::getExecutionStatus, ReportStatus.Execution.SUBMITTING)
                .set(AiReport::getExecutionStatus, ReportStatus.Execution.QUEUED)
                .set(AiReport::getCurrentJobId, jobId)
                .setSql("version = version + 1"));
        return true;
    }

    @Transactional
    public boolean failed(IntegrationSubmission claim, String owner, String error, int maxAttempts) {
        int count = (claim.getAttemptCount() == null ? 0 : claim.getAttemptCount()) + 1;
        boolean exhausted = count >= maxAttempts;
        LocalDateTime retryAt = exhausted ? null : LocalDateTime.now(clock)
                .plusSeconds(Math.min(300, 5L * (1L << Math.min(count, 6))));
        int updated = finalizeUpdate(claim, owner,
                exhausted ? IntegrationSubmission.EXHAUSTED : IntegrationSubmission.RETRY_WAIT,
                retryAt, error, null);
        if (updated == 1 && exhausted) {
            // 只终结仍在等待这次 outbox 投递的报告；已进入 AI 执行或已换 attempt 的报告不受影响。
            reportMapper.update(null, Wrappers.<AiReport>lambdaUpdate()
                    .eq(AiReport::getId, claim.getBusinessId())
                    .eq(AiReport::getCurrentRevision, claim.getInputRevision())
                    .eq(AiReport::getCurrentAttempt, claim.getAttempt())
                    .eq(AiReport::getExecutionStatus, ReportStatus.Execution.SUBMITTING)
                    .set(AiReport::getExecutionStatus, ReportStatus.Execution.FAILED)
                    .set(AiReport::getReviewStatus, ReportStatus.Review.NOT_READY)
                    .setSql("version = version + 1"));
        }
        return updated == 1;
    }

    /** 版本错位或已取消的旧 outbox 终止，而不是每十分钟无限重试。 */
    @Transactional
    public boolean discard(IntegrationSubmission claim, String owner, String reason) {
        return finalizeUpdate(claim, owner, IntegrationSubmission.EXHAUSTED, null, reason, null) == 1;
    }

    private int finalizeUpdate(IntegrationSubmission claim, String owner, String status,
                               LocalDateTime nextRetryAt, String error, String jobId) {
        return submissionMapper.update(null, Wrappers.<IntegrationSubmission>lambdaUpdate()
                .eq(IntegrationSubmission::getId, claim.getId())
                .eq(IntegrationSubmission::getStatus, IntegrationSubmission.DELIVERING)
                .eq(IntegrationSubmission::getLeaseOwner, owner)
                .eq(IntegrationSubmission::getVersion, claim.getVersion())
                .set(IntegrationSubmission::getStatus, status)
                .set(IntegrationSubmission::getNextRetryAt, nextRetryAt)
                .set(IntegrationSubmission::getLastError, error)
                .set(jobId != null, IntegrationSubmission::getJobId, jobId)
                .set(IntegrationSubmission::getLeaseOwner, null)
                .set(IntegrationSubmission::getLeaseExpiresAt, null)
                .setSql("attempt_count = attempt_count + 1, version = version + 1"));
    }
}
