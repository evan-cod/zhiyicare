package com.hexiao.zhiyiyunhu.modules.facility.domain;

import com.baomidou.mybatisplus.annotation.TableName;

@TableName("bed")
public class Bed {
    public static final String STATUS_ENABLED = "ENABLED";
    public static final String STATUS_DISABLED = "DISABLED";

    private Long id;
    private Long roomId;
    private String bedNo;
    private String status;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getRoomId() { return roomId; }
    public void setRoomId(Long roomId) { this.roomId = roomId; }
    public String getBedNo() { return bedNo; }
    public void setBedNo(String bedNo) { this.bedNo = bedNo; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
