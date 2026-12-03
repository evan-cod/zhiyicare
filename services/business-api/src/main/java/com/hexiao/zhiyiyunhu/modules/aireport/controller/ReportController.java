package com.hexiao.zhiyiyunhu.modules.aireport.controller;

import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportService;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.CreateReportRequest;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.ReportListItem;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.ReportView;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.ReviewRequest;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.SaveInputRequest;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.SubmitResponse;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import com.hexiao.zhiyiyunhu.shared.PageQuery;
import com.hexiao.zhiyiyunhu.shared.PageResult;
import jakarta.validation.Valid;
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
@RequestMapping("/api/v1/reports")
public class ReportController {

    private final ReportService service;
    private final PermissionChecker permissions;

    public ReportController(ReportService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResponse<PageResult<ReportListItem>> list(@RequestParam(required = false) Long residentId,
                                                        @RequestParam(required = false) String reviewStatus,
                                                        @RequestParam(required = false) Long page,
                                                        @RequestParam(required = false) Long size) {
        CurrentUserView user = permissions.requirePermission("report:read");
        PageQuery query = PageQuery.of(page, size);
        return ApiResponse.of(service.list(user, residentId, reviewStatus, query.page(), query.size()));
    }

    @PostMapping
    public ApiResponse<Map<String, Long>> create(@Valid @RequestBody CreateReportRequest request) {
        CurrentUserView user = permissions.requirePermission("report:create");
        return ApiResponse.of(Map.of("id", service.create(user, request)));
    }

    @GetMapping("/{id}")
    public ApiResponse<ReportView> get(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("report:read");
        return ApiResponse.of(service.get(user, id));
    }

    /** 修改草稿输入；已提交版本不可修改。 */
    @PatchMapping("/{id}/input")
    public ApiResponse<Void> saveInput(@PathVariable Long id, @Valid @RequestBody SaveInputRequest request) {
        CurrentUserView user = permissions.requirePermission("report:create");
        service.saveInput(user, id, request);
        return ApiResponse.of(null);
    }

    /** 补充资料：创建新输入版本，旧版本与旧结果保留。 */
    @PostMapping("/{id}/revisions")
    public ApiResponse<Map<String, Integer>> createRevision(@PathVariable Long id,
                                                            @Valid @RequestBody SaveInputRequest request) {
        CurrentUserView user = permissions.requirePermission("report:create");
        int revision = service.createRevision(user, id, request);
        return ApiResponse.of(Map.of("revision", revision));
    }

    @PostMapping("/{id}/submit")
    public ApiResponse<SubmitResponse> submit(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("report:create");
        return ApiResponse.of(service.submit(user, id));
    }

    /**
     * 审核：确认 / 驳回 / 要求补充资料。
     * 可选携带 expectedRevision/expectedAttempt/expectedResultVersion，用于检测审核错位。
     */
    @PostMapping("/{id}/reviews")
    public ApiResponse<Void> review(@PathVariable Long id, @Valid @RequestBody ReviewRequest request,
                                    @RequestParam(required = false) Integer expectedRevision,
                                    @RequestParam(required = false) Integer expectedAttempt,
                                    @RequestParam(required = false) Integer expectedResultVersion) {
        CurrentUserView user = permissions.requirePermission("report:review");
        service.review(user, id, request.decision(), request.comment(),
                expectedRevision, expectedAttempt, expectedResultVersion);
        return ApiResponse.of(null);
    }
}
