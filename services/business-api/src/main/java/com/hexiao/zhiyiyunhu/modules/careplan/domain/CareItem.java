package com.hexiao.zhiyiyunhu.modules.careplan.domain;

import com.baomidou.mybatisplus.annotation.TableName;

@TableName("care_item")
public class CareItem {
    private Long id;
    private String code;
    private String name;
    private String description;
    private String status;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
