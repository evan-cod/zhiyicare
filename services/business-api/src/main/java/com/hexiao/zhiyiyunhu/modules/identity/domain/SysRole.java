package com.hexiao.zhiyiyunhu.modules.identity.domain;

import com.baomidou.mybatisplus.annotation.TableName;

@TableName("sys_role")
public class SysRole {

    public static final String ADMIN = "ADMIN";
    public static final String SUPERVISOR = "SUPERVISOR";
    public static final String CAREGIVER = "CAREGIVER";

    private Long id;
    private String code;
    private String name;
    private String description;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}
