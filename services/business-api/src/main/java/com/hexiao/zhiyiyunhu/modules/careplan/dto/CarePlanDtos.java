package com.hexiao.zhiyiyunhu.modules.careplan.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

public final class CarePlanDtos {

    private CarePlanDtos() {
    }

    public record CreateCareItemRequest(@NotBlank @Size(max = 32) String code,
                                        @NotBlank @Size(max = 64) String name,
                                        @Size(max = 500) String description) {
    }

    public record CareItemView(Long id, String code, String name, String description, String status) {
    }

    public record CreatePlanRequest(@NotNull(message = "请选择老人") Long residentId,
                                    @NotNull LocalDate startDate,
                                    LocalDate endDate,
                                    @Size(max = 500) String note,
                                    @NotEmpty(message = "至少一个护理项目") @Valid List<PlanItemInput> items) {
    }

    public record PlanItemInput(@NotNull Long careItemId,
                                @NotBlank @Size(max = 64) String frequency,
                                @NotBlank(message = "请填写执行时间段") @Size(max = 255) String timeSlots,
                                LocalDate startDate,
                                LocalDate endDate,
                                Long assigneeId,
                                @Size(max = 255) String note) {
    }

    public record UpdateDraftRequest(List<PlanItemInput> items, LocalDate startDate, LocalDate endDate,
                                     @Size(max = 500) String note, @NotNull Integer version) {
    }

    public record PlanItemView(Long id, Long careItemId, String careItemName, String frequency,
                               String timeSlots, LocalDate startDate, LocalDate endDate,
                               Long assigneeId, String assigneeName, String note) {
    }

    public record CarePlanView(Long id, Long residentId, String residentName, Integer versionNo,
                               String status, LocalDate startDate, LocalDate endDate, String note,
                               String createdAt, Integer version, List<PlanItemView> items) {
    }

    public record StatusRequest(@NotBlank @Pattern(regexp = "ENABLED|DISABLED") String status) {
    }
}
