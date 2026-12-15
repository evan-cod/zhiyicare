package com.hexiao.zhiyiyunhu.modules.admission.controller;

import com.hexiao.zhiyiyunhu.modules.admission.application.AdmissionService;
import com.hexiao.zhiyiyunhu.modules.admission.dto.AdmissionDtos.AdmissionView;
import com.hexiao.zhiyiyunhu.modules.admission.dto.AdmissionDtos.AdmitRequest;
import com.hexiao.zhiyiyunhu.modules.admission.dto.AdmissionDtos.BedOptions;
import com.hexiao.zhiyiyunhu.modules.admission.dto.AdmissionDtos.DischargeRequest;
import com.hexiao.zhiyiyunhu.modules.admission.dto.AdmissionDtos.TransferRequest;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.modules.resident.application.ResidentService;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class AdmissionController {

    private final AdmissionService service;
    private final ResidentService residentService;
    private final PermissionChecker permissions;

    public AdmissionController(AdmissionService service, ResidentService residentService,
                               PermissionChecker permissions) {
        this.service = service;
        this.residentService = residentService;
        this.permissions = permissions;
    }

    @PostMapping("/admissions")
    public ApiResponse<Map<String, Long>> admit(@Valid @RequestBody AdmitRequest request) {
        CurrentUserView user = permissions.requirePermission("admission:manage");
        Long id = service.admit(user.id(), request.residentId(), request.bedId(), request.note());
        return ApiResponse.of(Map.of("id", id));
    }

    @GetMapping("/residents/{id}/admissions")
    public ApiResponse<List<AdmissionView>> history(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("admission:read");
        // 数据范围：先校验老人是否在可访问范围内
        residentService.requireAccessible(user, id);
        return ApiResponse.of(service.historyOf(user, id));
    }

    @GetMapping("/residents/{id}/admission")
    public ApiResponse<AdmissionView> current(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("admission:read");
        residentService.requireAccessible(user, id);
        return ApiResponse.of(service.currentOf(user, id));
    }

    @PostMapping("/admissions/{id}/transfer")
    public ApiResponse<Void> transfer(@PathVariable Long id, @Valid @RequestBody TransferRequest request) {
        CurrentUserView user = permissions.requirePermission("admission:manage");
        service.transfer(user.id(), id, request.bedId(), request.reason());
        return ApiResponse.of(null);
    }

    @PostMapping("/admissions/{id}/discharge")
    public ApiResponse<Void> discharge(@PathVariable Long id, @RequestBody(required = false) DischargeRequest request) {
        CurrentUserView user = permissions.requirePermission("admission:manage");
        service.discharge(user, id, request == null ? null : request.note());
        return ApiResponse.of(null);
    }

    @GetMapping("/beds/available")
    public ApiResponse<BedOptions> availableBeds() {
        permissions.requirePermission("admission:manage");
        return ApiResponse.of(service.availableBeds());
    }
}
