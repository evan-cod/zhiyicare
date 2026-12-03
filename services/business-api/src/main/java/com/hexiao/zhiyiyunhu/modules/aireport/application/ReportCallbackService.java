package com.hexiao.zhiyiyunhu.modules.aireport.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.IntegrationCallback;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportResult;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportStatus;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportCallbackDtos.AnalysisCallback;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportCallbackDtos.CallbackAck;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.AiReportMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.IntegrationCallbackMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.ReportResultMapper;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 回调处理。三类必须挡住的干扰：
 *
 * 1. 重复事件：同一 eventId 只处理一次，重复到达返回 IGNORED_DUPLICATE。
 * 2. 旧 attempt / 旧 revision：迟到的旧回调不得覆盖新一轮结果，返回 IGNORED_STALE。
 * 3. 旧 resultVersion：同一 attempt 内更早的结果不得覆盖更新的结果。
 *
 * 另外：回调永远不会改写审核状态。已经 CONFIRMED 的结果不会因为再来一个
 * 同版本回调而被重置为 PENDING；要产生新结果必须走新的输入版本或新 attempt。
 */
@Service
public class ReportCallbackService {

    private static final Logger log = LoggerFactory.getLogger(ReportCallbackService.class);

    private final AiReportMapper reportMapper;
    private final ReportResultMapper resultMapper;
    private final IntegrationCallbackMapper callbackMapper;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ReportCallbackService(AiReportMapper reportMapper, ReportResultMapper resultMapper,
                                 IntegrationCallbackMapper callbackMapper, ObjectMapper objectMapper, Clock clock) {
        this.reportMapper = reportMapper;
        this.resultMapper = resultMapper;
        this.callbackMapper = callbackMapper;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public CallbackAck handle(AnalysisCallback cb) {
        String digest = digestOf(cb);

        // 事件去重放在最前面：唯一索引是最终防线
        if (callbackMapper.selectCount(Wrappers.<IntegrationCallback>lambdaQuery()
                .eq(IntegrationCallback::getEventId, cb.eventId())) > 0) {
            return new CallbackAck("IGNORED_DUPLICATE", "事件已处理");
        }

        AiReport report = reportMapper.selectById(cb.reportId());
        if (report == null) {
            record(cb, digest, "REJECTED");
            throw BusinessException.notFound("报告不存在：" + cb.reportId());
        }

        String outcome = decide(report, cb);
        if (!"APPLIED".equals(outcome)) {
            record(cb, digest, outcome);
            log.info("回调未采纳 reportId={} eventId={} outcome={} (report r{}a{}v{} vs callback r{}a{}v{})",
                    cb.reportId(), cb.eventId(), outcome,
                    report.getCurrentRevision(), report.getCurrentAttempt(), report.getCurrentResultVersion(),
                    cb.inputRevision(), cb.attempt(), cb.resultVersion());
            return new CallbackAck(outcome, switch (outcome) {
                case "IGNORED_STALE" -> "旧版本结果，已忽略";
                default -> "回调已忽略";
            });
        }

        applyResult(report, cb);
        record(cb, digest, "APPLIED");
        return new CallbackAck("APPLIED", "已写入结果");
    }

    /** 只判断是否采纳，不写入任何业务状态。 */
    private String decide(AiReport report, AnalysisCallback cb) {
        if (!Objects.equals(cb.inputRevision(), report.getCurrentRevision())) {
            return "IGNORED_STALE";
        }
        if (!Objects.equals(cb.attempt(), report.getCurrentAttempt())) {
            return "IGNORED_STALE";
        }
        // 已确认 / 已驳回的结果不允许被同版本回调改写
        if (ReportStatus.Review.CONFIRMED.equals(report.getReviewStatus())
                || ReportStatus.Review.REJECTED.equals(report.getReviewStatus())) {
            if (cb.resultVersion() <= report.getCurrentResultVersion()) {
                return "IGNORED_STALE";
            }
            // 已审核后才来的更高版本结果：说明 AI 侧产生了新结果，需要主管重新审核
            return "APPLIED";
        }
        if (cb.resultVersion() < report.getCurrentResultVersion()) {
            return "IGNORED_STALE";
        }
        // 同一 resultVersion 的重复终态回调：结果已经存在，任何终态都不应重复写入。
        // 例外只给"同版本但状态确实前进"的情况（例如 RUNNING → SUCCEEDED 且版本号相同）。
        if (cb.resultVersion().equals(report.getCurrentResultVersion())
                && ReportStatus.Execution.TERMINAL.contains(report.getExecutionStatus())) {
            return "IGNORED_DUPLICATE";
        }
        return "APPLIED";
    }

    private void applyResult(AiReport report, AnalysisCallback cb) {
        // 结果表按 (reportId, attempt, resultVersion) 唯一写入
        ReportResult existing = resultMapper.selectOne(Wrappers.<ReportResult>lambdaQuery()
                .eq(ReportResult::getReportId, report.getId())
                .eq(ReportResult::getAttempt, cb.attempt())
                .eq(ReportResult::getResultVersion, cb.resultVersion())
                .last("LIMIT 1"));
        if (existing == null) {
            ReportResult result = new ReportResult();
            result.setReportId(report.getId());
            result.setAttempt(cb.attempt());
            result.setResultVersion(cb.resultVersion());
            result.setSummary(cb.summary());
            result.setAbnormalItems(writeJson(cb.abnormalItems()));
            result.setNeedsInput(writeJson(cb.needsInput()));
            result.setResultDigest(cb.resultDigest() == null ? "unknown" : cb.resultDigest());
            resultMapper.insert(result);
        }

        report.setExecutionStatus(cb.status());
        report.setCurrentResultVersion(cb.resultVersion());
        report.setCurrentResultRef("result:" + cb.attempt() + ":" + cb.resultVersion());
        if (cb.jobId() != null) {
            report.setCurrentJobId(cb.jobId());
        }
        if (cb.summary() != null) {
            report.setSummary(cb.summary());
        }

        // 审核状态只在成功产出结果时前进到 PENDING；
        // 已确认/已驳回的结果被新版本覆盖时才回到 NOT_READY 等待重新审核。
        if (ReportStatus.Execution.SUCCEEDED.equals(cb.status())) {
            report.setReviewStatus(ReportStatus.Review.PENDING);
        } else if (ReportStatus.Execution.NEEDS_INPUT.equals(cb.status())) {
            // AI 读不出内容：这是执行侧的缺口，不是审核结论
            report.setReviewStatus(ReportStatus.Review.NOT_READY);
        } else if (ReportStatus.Execution.FAILED.equals(cb.status())) {
            report.setReviewStatus(ReportStatus.Review.NOT_READY);
        }
        reportMapper.updateById(report);
    }

    private void record(AnalysisCallback cb, String digest, String outcome) {
        IntegrationCallback row = new IntegrationCallback();
        row.setEventId(cb.eventId());
        row.setBusinessId(cb.reportId());
        row.setJobId(cb.jobId());
        row.setAttempt(cb.attempt());
        row.setRevision(cb.inputRevision());
        row.setResultVersion(cb.resultVersion());
        row.setPayloadDigest(digest);
        row.setOutcome(outcome);
        row.setReceivedAt(LocalDateTime.now(clock));
        try {
            callbackMapper.insert(row);
        } catch (DuplicateKeyException e) {
            // 并发重复事件：唯一索引兜底，视为已处理
            log.debug("并发重复回调被唯一索引拦截 eventId={}", cb.eventId());
        }
    }

    private String writeJson(Object value) {
        if (value == null) return null;
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }

    private String digestOf(AnalysisCallback cb) {
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(writeJson(cb).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            return "unknown";
        }
    }
}
