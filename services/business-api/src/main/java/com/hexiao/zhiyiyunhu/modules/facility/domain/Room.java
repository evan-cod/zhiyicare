package com.hexiao.zhiyiyunhu.modules.facility.domain;

import com.baomidou.mybatisplus.annotation.TableName;

@TableName("room")
public class Room {
    private Long id;
    private Long floorId;
    private String name;
    private String roomNo;
    private String roomType;
    private String status;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getFloorId() { return floorId; }
    public void setFloorId(Long floorId) { this.floorId = floorId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getRoomNo() { return roomNo; }
    public void setRoomNo(String roomNo) { this.roomNo = roomNo; }
    public String getRoomType() { return roomType; }
    public void setRoomType(String roomType) { this.roomType = roomType; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
