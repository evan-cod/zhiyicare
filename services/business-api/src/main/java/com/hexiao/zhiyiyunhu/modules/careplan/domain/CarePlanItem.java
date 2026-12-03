package com.hexiao.zhiyiyunhu.modules.careplan.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDate;

@TableName("care_plan_item")
public class CarePlanItem {
    private Long id;
    private Long planId;
    private Long careItemId;
    private String frequency;
    private String timeSlots;
    private LocalDate startDate;
    private LocalDate endDate;
    private Long assigneeId;
    private String note;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getPlanId() { return planId; }
    public void setPlanId(Long planId) { this.planId = planId; }
    public Long getCareItemId() { return careItemId; }
    public void setCareItemId(Long careItemId) { this.careItemId = careItemId; }
    public String getFrequency() { return frequency; }
    public void setFrequency(String frequency) { this.frequency = frequency; }
    public String getTimeSlots() { return timeSlots; }
    public void setTimeSlots(String timeSlots) { this.timeSlots = timeSlots; }
    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
    public Long getAssigneeId() { return assigneeId; }
    public void setAssigneeId(Long assigneeId) { this.assigneeId = assigneeId; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
}
