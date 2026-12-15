package com.hexiao.zhiyiyunhu.modules.aireport.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public final class ReportCallbackDtos {

    private ReportCallbackDtos() {
    }

    /**
     * AI 服务回调。eventId 去重；revision/attempt/resultVersion 三元组决定是否采纳。
     * status 只取执行状态的终态或进行中值，不包含审核结论。
     */
    public record AnalysisCallback(@NotBlank String eventId,
                                   @NotNull Long reportId,
                                   String jobId,
                                   @NotNull Integer inputRevision,
                                   @NotNull Integer attempt,
                                   @NotNull Integer resultVersion,
                                   @NotBlank String status,
                                   String stage,
                                   String summary,
                                   List<AbnormalItem> abnormalItems,
                                   List<String> needsInput,
                                   String resultDigest,
                                   List<JsonNode> warnings,
                                   List<JsonNode> sourceReferences,
                                   JsonNode modelMetadata) {
    }

    public record AbnormalItem(@NotBlank String name, String rawValue, String unit,
                               String referenceText, String note) {
    }

    public record CallbackAck(String outcome, String message) {
    }
}
