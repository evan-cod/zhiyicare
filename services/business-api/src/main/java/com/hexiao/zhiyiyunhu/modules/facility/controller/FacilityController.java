package com.hexiao.zhiyiyunhu.modules.facility.controller;

import com.hexiao.zhiyiyunhu.modules.facility.application.FacilityService;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.BedLayoutView;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.CreateBedRequest;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.CreateBuildingRequest;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.CreateFloorRequest;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.CreateRoomRequest;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.StatusRequest;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.StructureView;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class FacilityController {

    private final FacilityService service;
    private final PermissionChecker permissions;

    public FacilityController(FacilityService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @GetMapping("/bed-layout")
    public ApiResponse<List<BedLayoutView>> layout() {
        CurrentUserView user = permissions.requirePermission("facility:read");
        return ApiResponse.of(service.layout(user.id(), user.isSupervisor()));
    }

    /** 结构目录：给配置者用，不含任何入住老人信息。 */
    @GetMapping("/bed-structure")
    public ApiResponse<List<StructureView>> structure() {
        permissions.requirePermission("facility:manage");
        return ApiResponse.of(service.structure());
    }

    @PostMapping("/buildings")
    public ApiResponse<Map<String, Long>> createBuilding(@Valid @RequestBody CreateBuildingRequest request) {
        CurrentUserView actor = permissions.requirePermission("facility:manage");
        return ApiResponse.of(Map.of("id", service.createBuilding(actor, request)));
    }

    @PostMapping("/floors")
    public ApiResponse<Map<String, Long>> createFloor(@Valid @RequestBody CreateFloorRequest request) {
        CurrentUserView actor = permissions.requirePermission("facility:manage");
        return ApiResponse.of(Map.of("id", service.createFloor(actor, request)));
    }

    @PostMapping("/rooms")
    public ApiResponse<Map<String, Long>> createRoom(@Valid @RequestBody CreateRoomRequest request) {
        CurrentUserView actor = permissions.requirePermission("facility:manage");
        return ApiResponse.of(Map.of("id", service.createRoom(actor, request)));
    }

    @PostMapping("/beds")
    public ApiResponse<Map<String, Long>> createBed(@Valid @RequestBody CreateBedRequest request) {
        CurrentUserView actor = permissions.requirePermission("facility:manage");
        return ApiResponse.of(Map.of("id", service.createBed(actor, request)));
    }

    @PatchMapping("/beds/{id}")
    public ApiResponse<Void> setBedStatus(@PathVariable Long id, @Valid @RequestBody StatusRequest request) {
        CurrentUserView actor = permissions.requirePermission("facility:manage");
        service.setBedStatus(actor, id, request.status());
        return ApiResponse.of(null);
    }
}
