package com.hexiao.zhiyiyunhu.modules.careplan.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Careplan capabilities used by task generation and discharge coordination. */
public interface CarePlanApi {
    record TaskPlan(Long id, Long residentId, LocalDate startDate, LocalDate endDate) {}
    record TaskPlanItem(Long id, Long careItemId, LocalDate startDate, LocalDate endDate,
                        String timeSlots, Long assigneeId) {}

    TaskPlan requireActivePlanForTasks(Long planId);
    List<TaskPlanItem> taskItems(Long planId);
    Map<Long, String> itemNames(List<Long> ids);

    /** Lock the active plan and validate its resident, care items and assignees. */
    boolean lockAndValidatePlanForGeneration(Long planId, Long residentId);
    boolean hasActivePlan(Long residentId);
}
