package com.hexiao.zhiyiyunhu.modules.facility.domain;

import com.baomidou.mybatisplus.annotation.TableName;

@TableName("floor")
public class Floor {
    private Long id;
    private Long buildingId;
    private String name;
    private Integer floorNo;
    private String status;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getBuildingId() { return buildingId; }
    public void setBuildingId(Long buildingId) { this.buildingId = buildingId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public Integer getFloorNo() { return floorNo; }
    public void setFloorNo(Integer floorNo) { this.floorNo = floorNo; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
