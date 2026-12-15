package com.hexiao.zhiyiyunhu.modules.dashboard.controller;

import com.hexiao.zhiyiyunhu.modules.dashboard.application.DashboardService;
import com.hexiao.zhiyiyunhu.modules.dashboard.dto.DashboardDtos.DashboardCharts;
import com.hexiao.zhiyiyunhu.modules.dashboard.dto.DashboardDtos.Overview;
import com.hexiao.zhiyiyunhu.modules.dashboard.dto.DashboardDtos.SystemOverview;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/dashboard")
public class DashboardController {

    private final DashboardService service;
    private final PermissionChecker permissions;

    public DashboardController(DashboardService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @GetMapping("/overview")
    public ApiResponse<Overview> overview() {
        CurrentUserView user = permissions.requirePermission("dashboard:read");
        return ApiResponse.of(service.overview(user));
    }

    @GetMapping("/system")
    public ApiResponse<SystemOverview> system() {
        return ApiResponse.of(service.system(permissions.requirePermission("system:manage")));
    }

    @GetMapping("/charts")
    public ApiResponse<DashboardCharts> charts(@RequestParam(defaultValue = "14") int days) {
        CurrentUserView user = permissions.requirePermission("dashboard:read");
        return ApiResponse.of(service.charts(user, days));
    }
}
