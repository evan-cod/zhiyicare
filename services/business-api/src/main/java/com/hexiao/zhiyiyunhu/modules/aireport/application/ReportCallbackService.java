package com.hexiao.zhiyiyunhu.modules.aireport.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.IntegrationCallback;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportInput;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportInputFile;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportResult;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportStatus;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportCallbackDtos.AnalysisCallback;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportCallbackDtos.CallbackAck;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.AiReportMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.IntegrationCallbackMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.ReportResultMapper;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
    private final ReportService reportService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ReportCallbackService(AiReportMapper reportMapper, ReportResultMapper resultMapper,
                                 IntegrationCallbackMapper callbackMapper, ReportService reportService,
                                 ObjectMapper objectMapper, Clock clock) {
        this.reportMapper = reportMapper;
        this.resultMapper = resultMapper;
        this.callbackMapper = callbackMapper;
        this.reportService = reportService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public CallbackAck handle(AnalysisCallback cb) {
        if (cb.resultVersion() == null || cb.resultVersion() <= 0
                || !java.util.Set.of(ReportStatus.Execution.QUEUED, ReportStatus.Execution.RUNNING,
                        ReportStatus.Execution.SUCCEEDED, ReportStatus.Execution.FAILED,
                        ReportStatus.Execution.NEEDS_INPUT, ReportStatus.Execution.CANCELLED).contains(cb.status())) {
            throw BusinessException.invalid("回调状态或结果版本不合法");
        }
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

        if (ReportStatus.Execution.SUCCEEDED.equals(cb.status())) {
            requireCompleteSources(report, cb);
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
        if (cb.jobId() != null && report.getCurrentJobId() != null
                && !Objects.equals(cb.jobId(), report.getCurrentJobId())) {
            return "IGNORED_STALE";
        }
        // 显式取消后，本轮迟到结果不能复活报告；retry 会创建新的 attempt。
        if (ReportStatus.Execution.CANCELLED.equals(report.getExecutionStatus())) {
            return "IGNORED_STALE";
        }
        // 审核已经结束后，任何新分析都必须显式创建 revision；同 attempt 的迟到事件不能重置审核。
        if (ReportStatus.Review.CONFIRMED.equals(report.getReviewStatus())
                || ReportStatus.Review.REJECTED.equals(report.getReviewStatus())
                || ReportStatus.Review.NEEDS_MORE_INPUT.equals(report.getReviewStatus())) {
            return "IGNORED_STALE";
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

    private void requireCompleteSources(AiReport report, AnalysisCallback cb) {
        List<JsonNode> warnings = cb.warnings() == null ? List.of() : cb.warnings();
        if (warnings.stream().anyMatch(warning -> "BLOCKING".equals(warning.path("severity").asText()))) {
            throw BusinessException.invalid("成功结果仍包含阻断告警，不能进入待审核");
        }
        ReportInput input = reportService.currentInput(report);
        List<ReportInputFile> links = reportService.inputFilesOf(input.getId());
        List<JsonNode> references = cb.sourceReferences() == null ? List.of() : cb.sourceReferences();
        Map<String, JsonNode> byFile = new HashMap<>();
        for (JsonNode reference : references) {
            String fileId = reference.path("fileId").asText("");
            if (fileId.isBlank() || byFile.put(fileId, reference) != null) {
                throw BusinessException.invalid("成功结果的附件来源引用不完整");
            }
        }
        Set<String> required = new HashSet<>();
        for (ReportInputFile link : links) {
            String fileId = String.valueOf(link.getFileId());
            required.add(fileId);
            JsonNode reference = byFile.get(fileId);
            if (reference == null || !"COMPLETE".equals(reference.path("status").asText())
                    || link.getFileSha256() == null
                    || !link.getFileSha256().equalsIgnoreCase(reference.path("sha256").asText())) {
                throw BusinessException.invalid("成功结果缺少当前附件的完整来源或摘要");
            }
        }
        if (!required.equals(byFile.keySet())) {
            throw BusinessException.invalid("成功结果包含不属于当前输入版本的来源引用");
        }
    }

    private void applyResult(AiReport report, AnalysisCallback cb) {
        // 结果表按 reportId + inputRevision + attempt + resultVersion 唯一定位。
        ReportResult existing = resultMapper.selectOne(Wrappers.<ReportResult>lambdaQuery()
                .eq(ReportResult::getReportId, report.getId())
                .eq(ReportResult::getInputRevision, cb.inputRevision())
                .eq(ReportResult::getAttempt, cb.attempt())
                .eq(ReportResult::getResultVersion, cb.resultVersion())
                .last("LIMIT 1"));
        if (existing == null) {
            ReportResult result = new ReportResult();
            result.setReportId(report.getId());
            result.setInputRevision(cb.inputRevision());
            result.setAttempt(cb.attempt());
            result.setResultVersion(cb.resultVersion());
            result.setSummary(cb.summary());
            result.setAbnormalItems(writeJson(cb.abnormalItems()));
            result.setNeedsInput(writeJson(cb.needsInput()));
            result.setWarnings(writeJson(cb.warnings()));
            result.setSourceReferences(writeJson(cb.sourceReferences()));
            result.setModelMetadata(writeJson(cb.modelMetadata()));
            result.setResultDigest(cb.resultDigest() == null ? "unknown" : cb.resultDigest());
            resultMapper.insert(result);
        } else {
            // RUNNING 可能先建立同版本占位行；首个终态必须补全它。重复终态已在 decide 去重。
            existing.setSummary(cb.summary());
            existing.setAbnormalItems(writeJson(cb.abnormalItems()));
            existing.setNeedsInput(writeJson(cb.needsInput()));
            existing.setWarnings(writeJson(cb.warnings()));
            existing.setSourceReferences(writeJson(cb.sourceReferences()));
            existing.setModelMetadata(writeJson(cb.modelMetadata()));
            existing.setInputRevision(cb.inputRevision());
            existing.setResultDigest(cb.resultDigest() == null ? "unknown" : cb.resultDigest());
            if (resultMapper.updateById(existing) != 1) {
                throw new BusinessException(ErrorCode.VERSION_CONFLICT, "结果行已被其他操作更新，请重新对账");
            }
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

        // 审核状态只在成功产出结果时前进到 PENDING；已有审核结论的版本已在 decide 拒绝迟到回调。
        if (ReportStatus.Execution.SUCCEEDED.equals(cb.status())) {
            report.setReviewStatus(ReportStatus.Review.PENDING);
        } else if (ReportStatus.Execution.NEEDS_INPUT.equals(cb.status())) {
            // AI 读不出内容：这是执行侧的缺口，不是审核结论
            report.setReviewStatus(ReportStatus.Review.NOT_READY);
        } else if (ReportStatus.Execution.FAILED.equals(cb.status())
                || ReportStatus.Execution.CANCELLED.equals(cb.status())) {
            report.setReviewStatus(ReportStatus.Review.NOT_READY);
        }
        if (reportMapper.updateById(report) != 1) {
            // 结果行、回调收件箱和报告投影处于同一事务，版本冲突必须整体回滚。
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, "报告已被其他操作更新，回调将在对账时重新处理");
        }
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
            throw new IllegalStateException("报告结果扩展字段无法序列化", e);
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
