package com.hexiao.zhiyiyunhu.modules.careplan.controller;

import com.hexiao.zhiyiyunhu.modules.careplan.application.CarePlanService;
import com.hexiao.zhiyiyunhu.modules.careplan.dto.CarePlanDtos.CareItemView;
import com.hexiao.zhiyiyunhu.modules.careplan.dto.CarePlanDtos.CarePlanView;
import com.hexiao.zhiyiyunhu.modules.careplan.dto.CarePlanDtos.CreateCareItemRequest;
import com.hexiao.zhiyiyunhu.modules.careplan.dto.CarePlanDtos.CreatePlanRequest;
import com.hexiao.zhiyiyunhu.modules.careplan.dto.CarePlanDtos.StatusRequest;
import com.hexiao.zhiyiyunhu.modules.careplan.dto.CarePlanDtos.UpdateDraftRequest;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class CarePlanController {

    private final CarePlanService service;
    private final PermissionChecker permissions;

    public CarePlanController(CarePlanService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @GetMapping("/care-items")
    public ApiResponse<List<CareItemView>> careItems(@RequestParam(defaultValue = "true") boolean onlyEnabled) {
        permissions.requirePermission("care-plan:read");
        return ApiResponse.of(service.listCareItems(onlyEnabled));
    }

    @PostMapping("/care-items")
    public ApiResponse<Map<String, Long>> createCareItem(@Valid @RequestBody CreateCareItemRequest request) {
        permissions.requirePermission("care-plan:manage");
        return ApiResponse.of(Map.of("id", service.createCareItem(request)));
    }

    @PatchMapping("/care-items/{id}")
    public ApiResponse<Void> setCareItemStatus(@PathVariable Long id, @Valid @RequestBody StatusRequest request) {
        permissions.requirePermission("care-plan:manage");
        service.setCareItemStatus(id, request.status());
        return ApiResponse.of(null);
    }

    @GetMapping("/residents/{id}/care-plans")
    public ApiResponse<List<CarePlanView>> listByResident(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("care-plan:read");
        return ApiResponse.of(service.listByResident(user, id));
    }

    @GetMapping("/care-plans/{id}")
    public ApiResponse<CarePlanView> get(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("care-plan:read");
        return ApiResponse.of(service.get(user, id));
    }

    @PostMapping("/care-plans")
    public ApiResponse<Map<String, Long>> create(@Valid @RequestBody CreatePlanRequest request) {
        CurrentUserView user = permissions.requirePermission("care-plan:manage");
        return ApiResponse.of(Map.of("id", service.createDraft(user, request)));
    }

    @PatchMapping("/care-plans/{id}")
    public ApiResponse<Void> update(@PathVariable Long id, @Valid @RequestBody UpdateDraftRequest request) {
        CurrentUserView user = permissions.requirePermission("care-plan:manage");
        service.updateDraft(user, id, request);
        return ApiResponse.of(null);
    }

    @PostMapping("/care-plans/{id}/publish")
    public ApiResponse<Void> publish(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("care-plan:manage");
        service.publish(user, id);
        return ApiResponse.of(null);
    }

    @PostMapping("/care-plans/{id}/archive")
    public ApiResponse<Void> archive(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("care-plan:manage");
        service.archive(user, id);
        return ApiResponse.of(null);
    }
}
