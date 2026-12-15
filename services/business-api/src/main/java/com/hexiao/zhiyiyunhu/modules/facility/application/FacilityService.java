package com.hexiao.zhiyiyunhu.modules.facility.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.audit.api.AuditApi;
import com.hexiao.zhiyiyunhu.modules.facility.api.FacilityApi;
import com.hexiao.zhiyiyunhu.modules.facility.domain.Bed;
import com.hexiao.zhiyiyunhu.modules.facility.domain.Building;
import com.hexiao.zhiyiyunhu.modules.facility.domain.Floor;
import com.hexiao.zhiyiyunhu.modules.facility.domain.Room;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.BedLayoutView;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.BedView;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.CreateBedRequest;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.CreateBuildingRequest;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.CreateFloorRequest;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.CreateRoomRequest;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.FloorView;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.OccupancyView;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.RoomView;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.StructureBed;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.StructureFloor;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.StructureRoom;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.StructureView;
import com.hexiao.zhiyiyunhu.modules.facility.api.BedOccupancyPort;
import com.hexiao.zhiyiyunhu.modules.facility.infrastructure.BedMapper;
import com.hexiao.zhiyiyunhu.modules.facility.infrastructure.BuildingMapper;
import com.hexiao.zhiyiyunhu.modules.facility.infrastructure.FloorMapper;
import com.hexiao.zhiyiyunhu.modules.facility.infrastructure.RoomMapper;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FacilityService implements FacilityApi {

    private final BuildingMapper buildingMapper;
    private final FloorMapper floorMapper;
    private final RoomMapper roomMapper;
    private final BedMapper bedMapper;
    private final BedOccupancyPort occupancyPort;
    private final ResidentAccessApi residentAccessApi;
    private final JdbcTemplate jdbc;
    private final AuditApi auditApi;

    public FacilityService(BuildingMapper buildingMapper, FloorMapper floorMapper, RoomMapper roomMapper,
                           BedMapper bedMapper, BedOccupancyPort occupancyPort,
                           ResidentAccessApi residentAccessApi, JdbcTemplate jdbc, AuditApi auditApi) {
        this.buildingMapper = buildingMapper;
        this.floorMapper = floorMapper;
        this.roomMapper = roomMapper;
        this.bedMapper = bedMapper;
        this.occupancyPort = occupancyPort;
        this.residentAccessApi = residentAccessApi;
        this.jdbc = jdbc;
        this.auditApi = auditApi;
    }

    // ---------- 结构配置 ----------

    @Transactional
    public Long createBuilding(CurrentUserView actor, CreateBuildingRequest req) {
        Building b = new Building();
        b.setName(req.name().trim());
        b.setCode(req.code().trim());
        b.setSortOrder(req.sortOrder() == null ? 0 : req.sortOrder());
        b.setStatus("ENABLED");
        buildingMapper.insert(b);
        auditApi.success(actor, AuditApi.Action.FACILITY_CONFIG_CREATE, AuditApi.ObjectType.BUILDING,
                b.getId(), null, new AuditApi.Metadata(null, null, null, b.getStatus()));
        return b.getId();
    }

    @Transactional
    public Long createFloor(CurrentUserView actor, CreateFloorRequest req) {
        if (buildingMapper.selectById(req.buildingId()) == null) {
            throw BusinessException.notFound("楼栋不存在");
        }
        Floor f = new Floor();
        f.setBuildingId(req.buildingId());
        f.setName(req.name().trim());
        f.setFloorNo(req.floorNo());
        f.setStatus("ENABLED");
        floorMapper.insert(f);
        auditApi.success(actor, AuditApi.Action.FACILITY_CONFIG_CREATE, AuditApi.ObjectType.FLOOR,
                f.getId(), null, new AuditApi.Metadata(null, null, null, f.getStatus()));
        return f.getId();
    }

    @Transactional
    public Long createRoom(CurrentUserView actor, CreateRoomRequest req) {
        if (floorMapper.selectById(req.floorId()) == null) {
            throw BusinessException.notFound("楼层不存在");
        }
        Room r = new Room();
        r.setFloorId(req.floorId());
        r.setName(req.name().trim());
        r.setRoomNo(req.roomNo().trim());
        r.setRoomType(req.roomType() == null ? "SINGLE" : req.roomType());
        r.setStatus("ENABLED");
        roomMapper.insert(r);
        auditApi.success(actor, AuditApi.Action.FACILITY_CONFIG_CREATE, AuditApi.ObjectType.ROOM,
                r.getId(), null, new AuditApi.Metadata(null, null, null, r.getStatus()));
        return r.getId();
    }

    @Transactional
    public Long createBed(CurrentUserView actor, CreateBedRequest req) {
        if (roomMapper.selectById(req.roomId()) == null) {
            throw BusinessException.notFound("房间不存在");
        }
        Bed bed = new Bed();
        bed.setRoomId(req.roomId());
        bed.setBedNo(req.bedNo().trim());
        bed.setStatus(Bed.STATUS_ENABLED);
        bedMapper.insert(bed);
        auditApi.success(actor, AuditApi.Action.FACILITY_CONFIG_CREATE, AuditApi.ObjectType.BED,
                bed.getId(), null, new AuditApi.Metadata(null, null, null, bed.getStatus()));
        return bed.getId();
    }

    @Transactional
    public void setBedStatus(CurrentUserView actor, Long bedId, String status) {
        if (!Set.of(Bed.STATUS_ENABLED, Bed.STATUS_DISABLED).contains(status)) {
            throw BusinessException.invalid("床位状态取值不合法");
        }
        Bed bed = bedMapper.selectById(bedId);
        if (bed == null) {
            throw BusinessException.notFound("床位不存在");
        }
        if (Bed.STATUS_DISABLED.equals(status) && occupancyPort.isOccupied(bedId)) {
            throw BusinessException.conflict("该床位仍有人在住，不能停用");
        }
        String fromStatus = bed.getStatus();
        bed.setStatus(status);
        if (bedMapper.updateById(bed) == 0) {
            throw BusinessException.conflict("床位状态已被其他操作更新，请刷新后重试");
        }
        auditApi.success(actor, AuditApi.Action.BED_STATUS_CHANGE, AuditApi.ObjectType.BED,
                bed.getId(), null, new AuditApi.Metadata(null, null, fromStatus, status));
    }

    // ---------- 布局查询 ----------

    /**
     * 床位布局按当前用户数据范围过滤：主管看到全部入住信息；
     * 护理员只看到自己负责老人的入住信息，其他床位显示为空闲但保留占用标记。
     */
    public List<BedLayoutView> layout(Long actorId, boolean supervisor) {
        List<Long> scope = residentAccessApi.scopedResidentIds(actorId, supervisor);
        Set<Long> scopeSet = scope == null ? null : Set.copyOf(new ArrayList<>(scope));

        List<OccupancyRow> rows = jdbc.query("""
                SELECT ar.bed_id, r.id AS resident_id, r.name, r.resident_no
                FROM active_residency ar JOIN resident r ON r.id = ar.resident_id
                """, (rs, i) -> new OccupancyRow(rs.getLong("bed_id"), rs.getLong("resident_id"),
                rs.getString("name"), rs.getString("resident_no")));
        Map<Long, OccupancyRow> byBed = new LinkedHashMap<>();
        rows.forEach(r -> byBed.put(r.bedId(), r));

        List<Building> buildings = buildingMapper.selectList(Wrappers.<Building>lambdaQuery()
                .orderByAsc(Building::getSortOrder).orderByAsc(Building::getId));
        List<BedLayoutView> result = new ArrayList<>();
        for (Building building : buildings) {
            List<Floor> floors = floorMapper.selectList(Wrappers.<Floor>lambdaQuery()
                    .eq(Floor::getBuildingId, building.getId()).orderByAsc(Floor::getFloorNo));
            List<FloorView> floorViews = new ArrayList<>();
            for (Floor floor : floors) {
                List<Room> rooms = roomMapper.selectList(Wrappers.<Room>lambdaQuery()
                        .eq(Room::getFloorId, floor.getId()).orderByAsc(Room::getRoomNo));
                List<RoomView> roomViews = new ArrayList<>();
                for (Room room : rooms) {
                    List<Bed> beds = bedMapper.selectList(Wrappers.<Bed>lambdaQuery()
                            .eq(Bed::getRoomId, room.getId()).orderByAsc(Bed::getBedNo));
                    List<BedView> bedViews = beds.stream().map(bed -> {
                        OccupancyRow occ = byBed.get(bed.getId());
                        OccupancyView view = null;
                        if (occ != null && (scopeSet == null || scopeSet.contains(occ.residentId()))) {
                            view = new OccupancyView(occ.residentId(), occ.name(), occ.residentNo());
                        } else if (occ != null) {
                            // 无授权时不暴露姓名，仅标记已占用
                            view = new OccupancyView(null, null, null);
                        }
                        return new BedView(bed.getId(), bed.getBedNo(), bed.getStatus(), view);
                    }).toList();
                    roomViews.add(new RoomView(room.getId(), room.getName(), room.getRoomNo(), room.getRoomType(), bedViews));
                }
                floorViews.add(new FloorView(floor.getId(), floor.getName(), floor.getFloorNo(), roomViews));
            }
            result.add(new BedLayoutView(building.getId(), building.getName(), floorViews));
        }
        return result;
    }

    private record OccupancyRow(Long bedId, Long residentId, String name, String residentNo) {
    }

    /**
     * 床位结构目录：只返回楼栋/楼层/房间/床位的物理结构与启停用状态，
     * 不查询在住关系。管理员可凭 facility:manage 访问，不会因此看到老人信息。
     */
    public List<StructureView> structure() {
        List<StructureView> result = new ArrayList<>();
        for (Building building : buildingMapper.selectList(Wrappers.<Building>lambdaQuery()
                .orderByAsc(Building::getSortOrder).orderByAsc(Building::getId))) {
            List<StructureFloor> floorViews = new ArrayList<>();
            for (Floor floor : floorMapper.selectList(Wrappers.<Floor>lambdaQuery()
                    .eq(Floor::getBuildingId, building.getId()).orderByAsc(Floor::getFloorNo))) {
                List<StructureRoom> roomViews = new ArrayList<>();
                for (Room room : roomMapper.selectList(Wrappers.<Room>lambdaQuery()
                        .eq(Room::getFloorId, floor.getId()).orderByAsc(Room::getRoomNo))) {
                    List<StructureBed> bedViews = bedMapper.selectList(Wrappers.<Bed>lambdaQuery()
                                    .eq(Bed::getRoomId, room.getId()).orderByAsc(Bed::getBedNo))
                            .stream().map(b -> new StructureBed(b.getId(), b.getBedNo(), b.getStatus())).toList();
                    roomViews.add(new StructureRoom(room.getId(), room.getName(), room.getRoomNo(), room.getRoomType(), bedViews));
                }
                floorViews.add(new StructureFloor(floor.getId(), floor.getName(), floor.getFloorNo(), roomViews));
            }
            result.add(new StructureView(building.getId(), building.getName(), floorViews));
        }
        return result;
    }

    // ---------- FacilityApi ----------

    @Override
    public Optional<BedRef> findEnabledBed(Long bedId) {
        Bed bed = bedMapper.selectById(bedId);
        if (bed == null || !Bed.STATUS_ENABLED.equals(bed.getStatus())) {
            return Optional.empty();
        }
        return Optional.of(new BedRef(bedId, bedLabel(bedId).orElse("床位" + bed.getBedNo())));
    }

    @Override
    public List<BedRef> listEnabledBeds() {
        return bedMapper.selectEnabledBedChoices();
    }

    @Override
    public Optional<String> bedLabel(Long bedId) {
        Bed bed = bedMapper.selectById(bedId);
        if (bed == null) {
            return Optional.empty();
        }
        Room room = roomMapper.selectById(bed.getRoomId());
        if (room == null) {
            return Optional.of(bed.getBedNo());
        }
        Floor floor = floorMapper.selectById(room.getFloorId());
        Building building = floor == null ? null : buildingMapper.selectById(floor.getBuildingId());
        StringBuilder sb = new StringBuilder();
        if (building != null) sb.append(building.getName()).append(' ');
        if (floor != null) sb.append(floor.getName()).append(' ');
        sb.append(room.getName()).append('-').append(bed.getBedNo());
        return Optional.of(sb.toString());
    }
}
