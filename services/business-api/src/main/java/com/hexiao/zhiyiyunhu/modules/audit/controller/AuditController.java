package com.hexiao.zhiyiyunhu.modules.audit.controller;

import com.hexiao.zhiyiyunhu.modules.audit.application.AuditService;
import com.hexiao.zhiyiyunhu.modules.audit.dto.AuditDtos.AuditEventQuery;
import com.hexiao.zhiyiyunhu.modules.audit.dto.AuditDtos.AuditEventView;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import com.hexiao.zhiyiyunhu.shared.PageResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/audit-events")
public class AuditController {

    private final AuditService auditService;
    private final PermissionChecker permissions;

    public AuditController(AuditService auditService, PermissionChecker permissions) {
        this.auditService = auditService;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResponse<PageResult<AuditEventView>> list(
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String objectType,
            @RequestParam(required = false) Long objectId,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) Long residentId,
            @RequestParam(required = false) Long actorId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) Long page,
            @RequestParam(required = false) Long size) {
        CurrentUserView actor = permissions.requirePermission("audit:read");
        AuditEventQuery query = new AuditEventQuery(action, objectType, objectId, result, residentId,
                actorId, from, to, page, size);
        return ApiResponse.of(auditService.search(actor, query));
    }
}
