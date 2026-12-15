package com.hexiao.zhiyiyunhu.modules.aireport.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class ReportDtos {

    private ReportDtos() {
    }

    public record CreateReportRequest(@NotNull Long residentId,
                                      @NotBlank @Size(max = 128) String title) {
    }

    /** 只有报告及输入均为 DRAFT 时可修改。 */
    public record SaveInputRequest(String manualText,
                                   List<MetricInput> metrics,
                                   List<Long> fileIds) {
    }

    public record MetricInput(@NotBlank String name,
                              @NotBlank String rawValue,
                              String unit,
                              String referenceText) {
    }

    /**
     * 四个期望版本均为必填。为兼容现有页面，也可通过同名 query 参数传递；
     * 服务端集中校验，省略任何一个都会返回 400，而不是退化为无条件审核。
     */
    public record ReviewRequest(@NotBlank @Pattern(regexp = "CONFIRMED|REJECTED|NEEDS_MORE_INPUT",
            message = "审核结论取值不合法") String decision,
                                @Size(max = 1000) String comment,
                                Integer expectedRevision,
                                Integer expectedAttempt,
                                Integer expectedResultVersion,
                                Integer expectedVersion) {
    }

    public record ReportView(Long id, Long residentId, String residentName, String title,
                             Integer currentRevision, String executionStatus, String reviewStatus,
                             Integer currentAttempt, Integer currentResultVersion,
                             String summary, String submittedAt, Integer version,
                             InputView currentInput, List<ReviewView> reviews) {
    }

    public record InputView(Integer revision, String status, String manualText,
                            List<FileView> files, boolean locked) {
    }

    public record FileView(Long fileId, String originalName, String contentType, long sizeBytes) {
    }

    public record ReviewView(String decision, String comment, String reviewerName, String createdAt,
                             Integer inputRevision, Integer attempt, Integer resultVersion) {
    }

    public record ReportListItem(Long id, Long residentId, String residentName, String title,
                                 String executionStatus, String reviewStatus, Integer currentRevision,
                                 String updatedAt) {
    }

    public record SubmitResponse(Long reportId, int revision, int attempt, String executionStatus) {
    }

    public record CancelResponse(Long reportId, int revision, int attempt,
                                 String executionStatus, String jobId) {
    }

    /** AI 进度与本地并发版本；jobId 只能来自 MySQL 当前 attempt，不能由客户端指定。 */
    public record ProgressView(Long reportId, String jobId, Integer inputRevision, Integer attempt,
                               String executionStatus, String stage, Integer progress,
                               Integer resultVersion, String syncStatus, String error,
                               String updatedAt, Integer version) {
    }

    /** 当前精确 (revision, attempt, resultVersion) 的 MySQL 结果快照。 */
    public record ResultView(Long reportId, String jobId, Integer inputRevision, Integer attempt,
                             Integer resultVersion, String executionStatus, String summary,
                             JsonNode abnormalItems, JsonNode needsInput, JsonNode warnings,
                             JsonNode sourceReferences, JsonNode modelMetadata, String resultDigest,
                             String createdAt, Integer version) {
    }
}
