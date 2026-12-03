package com.hexiao.zhiyiyunhu.modules.admission.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("admission_record")
public class AdmissionRecord {
    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_DISCHARGED = "DISCHARGED";

    private Long id;
    private Long residentId;
    private LocalDateTime admitAt;
    private LocalDateTime dischargeAt;
    private String status;
    private String note;
    private Long operatedBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getResidentId() { return residentId; }
    public void setResidentId(Long residentId) { this.residentId = residentId; }
    public LocalDateTime getAdmitAt() { return admitAt; }
    public void setAdmitAt(LocalDateTime admitAt) { this.admitAt = admitAt; }
    public LocalDateTime getDischargeAt() { return dischargeAt; }
    public void setDischargeAt(LocalDateTime dischargeAt) { this.dischargeAt = dischargeAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public Long getOperatedBy() { return operatedBy; }
    public void setOperatedBy(Long operatedBy) { this.operatedBy = operatedBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
