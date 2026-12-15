package com.hexiao.zhiyiyunhu.modules.caretask.controller;

import com.hexiao.zhiyiyunhu.modules.caretask.application.CareTaskService;
import com.hexiao.zhiyiyunhu.modules.caretask.dto.CareTaskDtos.BatchCreateRequest;
import com.hexiao.zhiyiyunhu.modules.caretask.dto.CareTaskDtos.BatchCreateResponse;
import com.hexiao.zhiyiyunhu.modules.caretask.dto.CareTaskDtos.CancelRequest;
import com.hexiao.zhiyiyunhu.modules.caretask.dto.CareTaskDtos.CompleteRequest;
import com.hexiao.zhiyiyunhu.modules.caretask.dto.CareTaskDtos.CorrectionRequest;
import com.hexiao.zhiyiyunhu.modules.caretask.dto.CareTaskDtos.ReassignRequest;
import com.hexiao.zhiyiyunhu.modules.caretask.dto.CareTaskDtos.TaskDetailView;
import com.hexiao.zhiyiyunhu.modules.caretask.dto.CareTaskDtos.TaskView;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import com.hexiao.zhiyiyunhu.shared.PageQuery;
import com.hexiao.zhiyiyunhu.shared.PageResult;
import jakarta.validation.Valid;
import java.time.LocalDate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/care-tasks")
public class CareTaskController {

    private final CareTaskService service;
    private final PermissionChecker permissions;

    public CareTaskController(CareTaskService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @PostMapping("/batches")
    public ApiResponse<BatchCreateResponse> generate(@Valid @RequestBody BatchCreateRequest request) {
        CurrentUserView user = permissions.requirePermission("care-task:create");
        return ApiResponse.of(service.generate(user, request.planId(), request.fromDate(), request.toDate()));
    }

    @GetMapping
    public ApiResponse<PageResult<TaskView>> list(@RequestParam(required = false) String status,
                                                  @RequestParam(required = false) LocalDate date,
                                                  @RequestParam(required = false) Long residentId,
                                                  @RequestParam(required = false) Long assigneeId,
                                                  @RequestParam(defaultValue = "false") boolean overdue,
                                                  @RequestParam(required = false) Long page,
                                                  @RequestParam(required = false) Long size) {
        CurrentUserView user = permissions.requirePermission("care-task:read");
        PageQuery query = PageQuery.of(page, size);
        return ApiResponse.of(service.list(user, status, date, residentId, assigneeId, overdue, query.page(), query.size()));
    }

    @GetMapping("/{id}")
    public ApiResponse<TaskDetailView> detail(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("care-task:read");
        return ApiResponse.of(service.detail(user, id));
    }

    @PostMapping("/{id}/start")
    public ApiResponse<TaskView> start(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("care-task:execute");
        return ApiResponse.of(service.start(user, id));
    }

    @PostMapping("/{id}/complete")
    public ApiResponse<TaskView> complete(@PathVariable Long id, @Valid @RequestBody CompleteRequest request) {
        CurrentUserView user = permissions.requirePermission("care-task:execute");
        return ApiResponse.of(service.complete(user, id, request.result(), request.note()));
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<TaskView> cancel(@PathVariable Long id, @RequestBody(required = false) CancelRequest request) {
        CurrentUserView user = permissions.requirePermission("care-task:manage");
        return ApiResponse.of(service.cancel(user, id, request == null ? null : request.reason()));
    }

    @PostMapping("/{id}/reopen")
    public ApiResponse<TaskView> reopen(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("care-task:manage");
        return ApiResponse.of(service.reopen(user, id));
    }

    @PostMapping("/{id}/reassign")
    public ApiResponse<TaskView> reassign(@PathVariable Long id, @Valid @RequestBody ReassignRequest request) {
        CurrentUserView user = permissions.requirePermission("care-task:manage");
        return ApiResponse.of(service.reassign(user, id, request.assigneeId()));
    }

    @PostMapping("/{id}/record-corrections")
    public ApiResponse<Void> correction(@PathVariable Long id, @Valid @RequestBody CorrectionRequest request) {
        CurrentUserView user = permissions.requirePermission("care-task:manage");
        service.correction(user, id, request);
        return ApiResponse.of(null);
    }
}
