package com.hexiao.zhiyiyunhu.modules.aireport.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportResult;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportStatus;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportCallbackDtos.AbnormalItem;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportCallbackDtos.AnalysisCallback;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.ProgressView;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.ResultView;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.AiReportMapper;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.ReportResultMapper;
import com.hexiao.zhiyiyunhu.platform.ai.AiServiceClient;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 以 MySQL 当前坐标对账 AI 作业。不会接受客户端提供的 Mongo jobId。
 * 终态始终经 ReportCallbackService 的版本规则进入业务库；暂时不可用或结果未投影时保留原状态。
 */
@Service
public class ReportReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReportReconciliationService.class);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final List<String> ACTIVE = List.of(
            ReportStatus.Execution.SUBMITTING, ReportStatus.Execution.QUEUED, ReportStatus.Execution.RUNNING);
    private static final List<String> AI_TERMINAL = List.of(
            ReportStatus.Execution.SUCCEEDED, ReportStatus.Execution.FAILED, ReportStatus.Execution.NEEDS_INPUT);

    private final AiReportMapper reportMapper;
    private final ReportResultMapper resultMapper;
    private final ReportCallbackService callbackService;
    private final AiServiceClient client;
    private final ObjectMapper objectMapper;
    private long reconciliationAfterId;

    public ReportReconciliationService(AiReportMapper reportMapper, ReportResultMapper resultMapper,
                                       ReportCallbackService callbackService, AiServiceClient client,
                                       ObjectMapper objectMapper) {
        this.reportMapper = reportMapper;
        this.resultMapper = resultMapper;
        this.callbackService = callbackService;
        this.client = client;
        this.objectMapper = objectMapper;
    }

    /** 单个当前报告的按需对账。所有远端字段先核对 job/report/revision/attempt。 */
    public ProgressView progress(AiReport report) {
        if (report.getCurrentJobId() == null || report.getCurrentJobId().isBlank()
                || !ACTIVE.contains(report.getExecutionStatus())) {
            return localProgress(report, null);
        }
        String jobId = report.getCurrentJobId();
        JsonNode remote;
        try {
            remote = client.get("/internal/v1/report-jobs/" + AiServiceClient.encode(jobId));
            if (!coordinatesMatch(report, jobId, remote)) {
                log.warn("忽略坐标不匹配的报告进度 reportId={} jobId={}", report.getId(), jobId);
                return localProgress(report, null);
            }
            String status = remote.path("status").asText();
            if (AI_TERMINAL.contains(status)) {
                importTerminal(report, remote);
            } else if (ReportStatus.Execution.QUEUED.equals(status)
                    || ReportStatus.Execution.RUNNING.equals(status)) {
                reportMapper.update(null, Wrappers.<AiReport>lambdaUpdate()
                        .eq(AiReport::getId, report.getId())
                        .eq(AiReport::getCurrentRevision, report.getCurrentRevision())
                        .eq(AiReport::getCurrentAttempt, report.getCurrentAttempt())
                        .eq(AiReport::getCurrentJobId, jobId)
                        .in(AiReport::getExecutionStatus, ACTIVE)
                        .set(AiReport::getExecutionStatus, status)
                        .setSql("version = version + 1"));
            }
        } catch (RuntimeException e) {
            // AI 暂不可用、结果尚未投影或并发版本冲突均不会把本地状态改坏。
            log.info("报告对账本轮未推进 reportId={} reason={}", report.getId(), e.getMessage());
            return localProgress(report, null);
        }

        AiReport latest = reportMapper.selectById(report.getId());
        if (latest == null) {
            return localProgress(report, null);
        }
        if (!Objects.equals(latest.getCurrentJobId(), jobId)
                || !Objects.equals(latest.getCurrentRevision(), report.getCurrentRevision())
                || !Objects.equals(latest.getCurrentAttempt(), report.getCurrentAttempt())) {
            return localProgress(latest, null);
        }
        return localProgress(latest, remote);
    }

    /** 读取 MySQL 当前精确 revision/attempt/resultVersion；不代理任意 Mongo 结果 ID。 */
    public ResultView result(AiReport report) {
        int resultVersion = report.getCurrentResultVersion() == null ? 0 : report.getCurrentResultVersion();
        if (resultVersion <= 0) {
            throw BusinessException.notFound("当前输入与分析尝试尚未产生结果");
        }
        ReportResult row = resultMapper.selectOne(Wrappers.<ReportResult>lambdaQuery()
                .eq(ReportResult::getReportId, report.getId())
                .eq(ReportResult::getInputRevision, report.getCurrentRevision())
                .eq(ReportResult::getAttempt, report.getCurrentAttempt())
                .eq(ReportResult::getResultVersion, resultVersion)
                .last("LIMIT 1"));
        if (row == null) {
            throw BusinessException.notFound("当前版本的结果尚未同步到业务库");
        }
        return new ResultView(report.getId(), report.getCurrentJobId(), report.getCurrentRevision(),
                report.getCurrentAttempt(), resultVersion, report.getExecutionStatus(), row.getSummary(),
                readJson(row.getAbnormalItems()), readJson(row.getNeedsInput()), readJson(row.getWarnings()),
                readJson(row.getSourceReferences()), readJson(row.getModelMetadata()), row.getResultDigest(),
                row.getCreatedAt() == null ? null : row.getCreatedAt().format(TS), report.getVersion());
    }

    /** 低频补偿按 ID 轮询，失败作业不能凭旧 updatedAt 永久占据前 20 个名额。 */
    @Scheduled(fixedDelayString = "${zyyh.report.reconcile-interval-ms:60000}", initialDelay = 30000)
    public void recoverActive() {
        List<AiReport> active = activeBatch();
        if (active.isEmpty() && reconciliationAfterId > 0) {
            reconciliationAfterId = 0;
            active = activeBatch();
        }
        if (active.isEmpty()) {
            return;
        }
        reconciliationAfterId = active.get(active.size() - 1).getId();
        for (AiReport report : active) {
            try {
                progress(report);
            } catch (RuntimeException e) {
                log.debug("低频报告对账跳过 reportId={}", report.getId(), e);
            }
        }
    }

    private List<AiReport> activeBatch() {
        return reportMapper.selectList(Wrappers.<AiReport>lambdaQuery()
                .in(AiReport::getExecutionStatus, ReportStatus.Execution.QUEUED, ReportStatus.Execution.RUNNING)
                .isNotNull(AiReport::getCurrentJobId)
                .gt(reconciliationAfterId > 0, AiReport::getId, reconciliationAfterId)
                .orderByAsc(AiReport::getId)
                .last("LIMIT 20"));
    }

    /** 在本地取消事务完成后调用；远端不可用不影响已经确定的 CANCELLED。 */
    public void cancelRemote(String jobId) {
        if (jobId == null || jobId.isBlank()) {
            return;
        }
        try {
            client.post("/internal/v1/report-jobs/" + AiServiceClient.encode(jobId) + "/cancel", Map.of());
        } catch (RuntimeException e) {
            log.info("远端报告取消暂未送达 jobId={}，本地保持 CANCELLED", jobId);
        }
    }

    private void importTerminal(AiReport report, JsonNode remote) {
        int resultVersion = remote.path("resultVersion").asInt(0);
        if (resultVersion <= 0) {
            return;
        }
        JsonNode row = client.get("/internal/v1/report-jobs/"
                + AiServiceClient.encode(report.getCurrentJobId()) + "/result");
        if (!coordinatesMatch(report, report.getCurrentJobId(), row)
                || row.path("resultVersion").asInt(0) != resultVersion
                || !remote.path("status").asText().equals(row.path("status").asText())) {
            log.warn("忽略坐标或结果版本不匹配的报告结果 reportId={}", report.getId());
            return;
        }
        JsonNode result = row.path("result");
        if (!result.isObject()) {
            return;
        }
        List<AbnormalItem> abnormalItems = objectMapper.convertValue(
                result.path("abnormalItems"), new TypeReference<>() {
                });
        List<String> needsInput = objectMapper.convertValue(
                result.path("needsInput"), new TypeReference<>() {
                });
        List<JsonNode> warnings = objectMapper.convertValue(
                result.path("warnings"), new TypeReference<>() {
                });
        List<JsonNode> sourceReferences = objectMapper.convertValue(
                result.path("sourceReferences"), new TypeReference<>() {
                });
        String status = remote.path("status").asText();
        AnalysisCallback callback = new AnalysisCallback(
                callbackEventId(report.getCurrentJobId(), resultVersion, status), report.getId(),
                report.getCurrentJobId(), report.getCurrentRevision(), report.getCurrentAttempt(), resultVersion,
                status, remote.path("stage").asText("done"), result.path("summary").asText(""),
                abnormalItems, needsInput, row.path("resultDigest").asText("unknown"),
                warnings, sourceReferences, result.path("modelMetadata"));
        callbackService.handle(callback);
    }

    private boolean coordinatesMatch(AiReport report, String expectedJobId, JsonNode remote) {
        return remote != null && remote.isObject()
                && expectedJobId.equals(remote.path("jobId").asText())
                && remote.path("reportId").canConvertToLong()
                && remote.path("reportId").asLong() == report.getId()
                && remote.path("inputRevision").isNumber()
                && remote.path("attempt").isNumber()
                && Objects.equals(remote.path("inputRevision").asInt(), report.getCurrentRevision())
                && Objects.equals(remote.path("attempt").asInt(), report.getCurrentAttempt());
    }

    /** 与 Python callbacks.report_event_id 使用完全相同的确定性规则。 */
    public static String callbackEventId(String jobId, int resultVersion, String status) {
        try {
            String raw = jobId + ":" + resultVersion + ":" + status;
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8))).substring(0, 32);
        } catch (Exception e) {
            throw new IllegalStateException("无法生成回调事件 ID", e);
        }
    }

    private ProgressView localProgress(AiReport report, JsonNode remote) {
        String execution = report.getExecutionStatus();
        boolean sameRemoteResult = remote != null
                && Objects.equals(report.getCurrentResultVersion(), remote.path("resultVersion").asInt(-1))
                && ReportStatus.Execution.TERMINAL.contains(execution);
        String localSync = ReportStatus.Execution.TERMINAL.contains(execution)
                ? (report.getCurrentResultVersion() != null && report.getCurrentResultVersion() > 0
                    ? "DELIVERED" : "NOT_READY")
                : ReportStatus.Execution.DRAFT.equals(execution) ? "NOT_READY" : "PENDING";
        String syncStatus = sameRemoteResult ? "DELIVERED"
                : remote == null ? localSync : remote.path("syncStatus").asText("PENDING");
        String stage = remote == null ? execution.toLowerCase() : remote.path("stage").asText(execution.toLowerCase());
        Integer progress = null;
        if (remote != null && remote.path("progress").isNumber()) {
            progress = remote.path("progress").asInt();
        } else if (ReportStatus.Execution.SUCCEEDED.equals(execution)) {
            progress = 100;
        }
        Integer remoteResultVersion = remote != null && remote.path("resultVersion").isNumber()
                ? remote.path("resultVersion").asInt() : report.getCurrentResultVersion();
        String error = remote != null && remote.path("error").isTextual()
                ? "分析执行失败，请稍后重试" : null;
        return new ProgressView(report.getId(), report.getCurrentJobId(), report.getCurrentRevision(),
                report.getCurrentAttempt(), execution, stage, progress, remoteResultVersion, syncStatus, error,
                report.getUpdatedAt() == null ? null : report.getUpdatedAt().format(TS), report.getVersion());
    }

    private JsonNode readJson(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(value);
        } catch (Exception e) {
            return null;
        }
    }
}
