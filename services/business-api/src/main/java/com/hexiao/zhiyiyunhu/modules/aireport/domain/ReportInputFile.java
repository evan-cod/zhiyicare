package com.hexiao.zhiyiyunhu.modules.aireport.domain;

import com.baomidou.mybatisplus.annotation.TableName;

@TableName("ai_report_input_file")
public class ReportInputFile {

    private Long id;
    private Long inputId;
    private Long fileId;
    private String fileSha256;
    private Integer sortOrder;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getInputId() { return inputId; }
    public void setInputId(Long inputId) { this.inputId = inputId; }
    public Long getFileId() { return fileId; }
    public void setFileId(Long fileId) { this.fileId = fileId; }
    public String getFileSha256() { return fileSha256; }
    public void setFileSha256(String fileSha256) { this.fileSha256 = fileSha256; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
}
