package com.hexiao.zhiyiyunhu.modules.aireport.dto;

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

    /** 草稿输入。只在 report 处于 DRAFT 或上一轮已终结时可改。 */
    public record SaveInputRequest(String manualText,
                                   List<MetricInput> metrics,
                                   List<Long> fileIds) {
    }

    public record MetricInput(@NotBlank String name,
                              @NotBlank String rawValue,
                              String unit,
                              String referenceText) {
    }

    public record ReviewRequest(@NotBlank @Pattern(regexp = "CONFIRMED|REJECTED|NEEDS_MORE_INPUT",
            message = "审核结论取值不合法") String decision,
                                @Size(max = 1000) String comment) {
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

    /** 提交结果：202 受理，返回本轮 revision 与 attempt。 */
    public record SubmitResponse(Long reportId, int revision, int attempt, String executionStatus) {
    }
}
