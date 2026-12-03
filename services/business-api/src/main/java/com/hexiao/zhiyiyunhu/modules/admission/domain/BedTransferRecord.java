package com.hexiao.zhiyiyunhu.modules.admission.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("bed_transfer_record")
public class BedTransferRecord {
    private Long id;
    private Long admissionId;
    private Long fromBedId;
    private Long toBedId;
    private LocalDateTime transferAt;
    private String reason;
    private Long operatedBy;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getAdmissionId() { return admissionId; }
    public void setAdmissionId(Long admissionId) { this.admissionId = admissionId; }
    public Long getFromBedId() { return fromBedId; }
    public void setFromBedId(Long fromBedId) { this.fromBedId = fromBedId; }
    public Long getToBedId() { return toBedId; }
    public void setToBedId(Long toBedId) { this.toBedId = toBedId; }
    public LocalDateTime getTransferAt() { return transferAt; }
    public void setTransferAt(LocalDateTime transferAt) { this.transferAt = transferAt; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public Long getOperatedBy() { return operatedBy; }
    public void setOperatedBy(Long operatedBy) { this.operatedBy = operatedBy; }
}
