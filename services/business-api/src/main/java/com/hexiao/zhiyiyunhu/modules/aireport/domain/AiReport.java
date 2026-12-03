package com.hexiao.zhiyiyunhu.modules.aireport.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;

@TableName("ai_report")
public class AiReport {

    private Long id;
    private Long residentId;
    private String title;
    private Integer currentRevision;
    private String executionStatus;
    private String reviewStatus;
    private Integer currentAttempt;
    private String currentJobId;
    private Integer currentResultVersion;
    private String currentResultRef;
    private String summary;
    private Long submittedBy;
    private LocalDateTime submittedAt;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    @Version
    private Integer version;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getResidentId() { return residentId; }
    public void setResidentId(Long residentId) { this.residentId = residentId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public Integer getCurrentRevision() { return currentRevision; }
    public void setCurrentRevision(Integer currentRevision) { this.currentRevision = currentRevision; }
    public String getExecutionStatus() { return executionStatus; }
    public void setExecutionStatus(String executionStatus) { this.executionStatus = executionStatus; }
    public String getReviewStatus() { return reviewStatus; }
    public void setReviewStatus(String reviewStatus) { this.reviewStatus = reviewStatus; }
    public Integer getCurrentAttempt() { return currentAttempt; }
    public void setCurrentAttempt(Integer currentAttempt) { this.currentAttempt = currentAttempt; }
    public String getCurrentJobId() { return currentJobId; }
    public void setCurrentJobId(String currentJobId) { this.currentJobId = currentJobId; }
    public Integer getCurrentResultVersion() { return currentResultVersion; }
    public void setCurrentResultVersion(Integer currentResultVersion) { this.currentResultVersion = currentResultVersion; }
    public String getCurrentResultRef() { return currentResultRef; }
    public void setCurrentResultRef(String currentResultRef) { this.currentResultRef = currentResultRef; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public Long getSubmittedBy() { return submittedBy; }
    public void setSubmittedBy(Long submittedBy) { this.submittedBy = submittedBy; }
    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
}
