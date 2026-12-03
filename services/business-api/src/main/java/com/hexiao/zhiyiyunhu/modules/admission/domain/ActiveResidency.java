package com.hexiao.zhiyiyunhu.modules.admission.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("active_residency")
public class ActiveResidency {
    private Long id;
    private Long residentId;
    private Long bedId;
    private Long admissionId;
    private LocalDateTime since;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getResidentId() { return residentId; }
    public void setResidentId(Long residentId) { this.residentId = residentId; }
    public Long getBedId() { return bedId; }
    public void setBedId(Long bedId) { this.bedId = bedId; }
    public Long getAdmissionId() { return admissionId; }
    public void setAdmissionId(Long admissionId) { this.admissionId = admissionId; }
    public LocalDateTime getSince() { return since; }
    public void setSince(LocalDateTime since) { this.since = since; }
}
