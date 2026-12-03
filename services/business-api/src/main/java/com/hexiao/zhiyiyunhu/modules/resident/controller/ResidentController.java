package com.hexiao.zhiyiyunhu.modules.resident.controller;

import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.resident.application.ResidentService;
import com.hexiao.zhiyiyunhu.modules.resident.dto.ResidentDtos.AssignRequest;
import com.hexiao.zhiyiyunhu.modules.resident.dto.ResidentDtos.CreateResidentRequest;
import com.hexiao.zhiyiyunhu.modules.resident.dto.ResidentDtos.ResidentResponse;
import com.hexiao.zhiyiyunhu.modules.resident.dto.ResidentDtos.UpdateResidentRequest;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import com.hexiao.zhiyiyunhu.shared.PageQuery;
import com.hexiao.zhiyiyunhu.shared.PageResult;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/residents")
public class ResidentController {

    private final ResidentService service;
    private final PermissionChecker permissions;

    public ResidentController(ResidentService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResponse<PageResult<ResidentResponse>> list(@RequestParam(required = false) String keyword,
                                                          @RequestParam(required = false) String status,
                                                          @RequestParam(required = false) Long page,
                                                          @RequestParam(required = false) Long size) {
        CurrentUserView user = permissions.requirePermission("resident:read");
        PageQuery query = PageQuery.of(page, size);
        return ApiResponse.of(service.list(user, keyword, status, query.page(), query.size()));
    }

    @GetMapping("/{id}")
    public ApiResponse<ResidentResponse> get(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("resident:read");
        return ApiResponse.of(service.get(user, id));
    }

    @PostMapping
    public ApiResponse<ResidentResponse> create(@Valid @RequestBody CreateResidentRequest request) {
        CurrentUserView user = permissions.requirePermission("resident:write");
        return ApiResponse.of(service.create(user, request));
    }

    @PatchMapping("/{id}")
    public ApiResponse<ResidentResponse> update(@PathVariable Long id,
                                                @Valid @RequestBody UpdateResidentRequest request) {
        CurrentUserView user = permissions.requirePermission("resident:write");
        return ApiResponse.of(service.update(user, id, request));
    }

    @PostMapping("/{id}/assignments")
    public ApiResponse<Void> assign(@PathVariable Long id, @RequestBody AssignRequest request) {
        CurrentUserView user = permissions.requirePermission("assignment:manage");
        service.assign(user, id, request.caregiverId(), request.startDate());
        return ApiResponse.of(null);
    }

    @DeleteMapping("/{id}/assignments/{caregiverId}")
    public ApiResponse<Void> unassign(@PathVariable Long id, @PathVariable Long caregiverId) {
        CurrentUserView user = permissions.requirePermission("assignment:manage");
        service.unassign(user, id, caregiverId);
        return ApiResponse.of(null);
    }
}
