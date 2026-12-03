package com.hexiao.zhiyiyunhu.modules.facility.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class FacilityDtos {

    private FacilityDtos() {
    }

    public record CreateBuildingRequest(@NotBlank @Size(max = 64) String name,
                                        @NotBlank @Size(max = 32) String code,
                                        Integer sortOrder) {
    }

    public record CreateFloorRequest(@NotNull Long buildingId, @NotBlank @Size(max = 64) String name,
                                     @NotNull Integer floorNo) {
    }

    public record CreateRoomRequest(@NotNull Long floorId, @NotBlank @Size(max = 64) String name,
                                    @NotBlank @Size(max = 32) String roomNo,
                                    @Pattern(regexp = "SINGLE|DOUBLE|MULTI", message = "房间类型取值不合法") String roomType) {
    }

    public record CreateBedRequest(@NotNull Long roomId, @NotBlank @Size(max = 32) String bedNo) {
    }

    public record StatusRequest(@NotBlank String status) {
    }

    /** 床位布局：楼栋 → 楼层 → 房间 → 床位，含当前入住状态。 */
    public record BedLayoutView(Long buildingId, String buildingName, List<FloorView> floors) {
    }

    public record FloorView(Long id, String name, Integer floorNo, List<RoomView> rooms) {
    }

    public record RoomView(Long id, String name, String roomNo, String roomType, List<BedView> beds) {
    }

    public record BedView(Long id, String bedNo, String status, @JsonInclude(JsonInclude.Include.ALWAYS) OccupancyView occupancy) {
    }

    /** 仅结构：不包含任何入住信息，供床位配置使用。 */
    public record StructureView(Long buildingId, String buildingName, List<StructureFloor> floors) {
    }

    public record StructureFloor(Long id, String name, Integer floorNo, List<StructureRoom> rooms) {
    }

    public record StructureRoom(Long id, String name, String roomNo, String roomType, List<StructureBed> beds) {
    }

    public record StructureBed(Long id, String bedNo, String status) {
    }

    /** occupancy 为空表示空闲；仅包含授权范围内可展示的最少字段。 */
    public record OccupancyView(Long residentId, String residentName, String residentNo) {
    }
}
