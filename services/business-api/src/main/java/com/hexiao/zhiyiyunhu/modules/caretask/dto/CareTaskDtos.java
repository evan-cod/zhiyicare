package com.hexiao.zhiyiyunhu.modules.caretask.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public final class CareTaskDtos {

    private CareTaskDtos() {
    }

    public record BatchCreateRequest(@NotNull Long planId,
                                     @NotNull LocalDate fromDate,
                                     @NotNull LocalDate toDate,
                                     @Size(max = 2000) String note) {
    }

    /** 逐老人结果：多老人批次允许部分成功，前端必须展示每位老人的结果。 */
    public record ResidentBatchResult(Long residentId, String residentName, String outcome,
                                      int created, int existing, int failed, String errorCode, String message) {
    }

    public record BatchCreateResponse(int totalResidents, int totalCreated, int totalExisting,
                                      int totalFailed, List<ResidentBatchResult> results) {
    }

    public record CompleteRequest(@Size(max = 32) String result, @Size(max = 500) String note) {
    }

    public record CancelRequest(@Size(max = 255) String reason) {
    }

    public record ReassignRequest(@NotNull Long assigneeId) {
    }

    public record CorrectionRequest(@Size(max = 500) String note, @Size(max = 32) String result) {
    }

    public record TaskView(Long id, Long residentId, String residentName, Long careItemId, String careItemName,
                           Long planId, String windowStart, String windowEnd, Long assigneeId, String assigneeName,
                           String status, Integer version) {
    }

    public record TaskDetailView(TaskView task, List<RecordView> records) {
    }

    public record RecordView(Long id, String action, String operatorName, String result, String note, String occurredAt) {
    }

    public record TaskQuery(String status, LocalDate date, Long residentId, Long assigneeId, Long page, Long size) {
    }
}
