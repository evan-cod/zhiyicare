package com.hexiao.zhiyiyunhu.modules.aireport.domain;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("ai_report_result")
public class ReportResult {

    private Long id;
    private Long reportId;
    private Integer inputRevision;
    private Integer attempt;
    private Integer resultVersion;
    private String summary;
    private String abnormalItems;
    private String needsInput;
    @TableField("warnings_json")
    private String warnings;
    @TableField("source_references_json")
    private String sourceReferences;
    @TableField("model_metadata_json")
    private String modelMetadata;
    private String resultDigest;
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getReportId() { return reportId; }
    public void setReportId(Long reportId) { this.reportId = reportId; }
    public Integer getInputRevision() { return inputRevision; }
    public void setInputRevision(Integer inputRevision) { this.inputRevision = inputRevision; }

    public Integer getAttempt() { return attempt; }
    public void setAttempt(Integer attempt) { this.attempt = attempt; }
    public Integer getResultVersion() { return resultVersion; }
    public void setResultVersion(Integer resultVersion) { this.resultVersion = resultVersion; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public String getAbnormalItems() { return abnormalItems; }
    public void setAbnormalItems(String abnormalItems) { this.abnormalItems = abnormalItems; }
    public String getNeedsInput() { return needsInput; }
    public void setNeedsInput(String needsInput) { this.needsInput = needsInput; }
    public String getWarnings() { return warnings; }
    public void setWarnings(String warnings) { this.warnings = warnings; }
    public String getSourceReferences() { return sourceReferences; }
    public void setSourceReferences(String sourceReferences) { this.sourceReferences = sourceReferences; }
    public String getModelMetadata() { return modelMetadata; }
    public void setModelMetadata(String modelMetadata) { this.modelMetadata = modelMetadata; }
    public String getResultDigest() { return resultDigest; }
    public void setResultDigest(String resultDigest) { this.resultDigest = resultDigest; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
