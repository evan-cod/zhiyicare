package com.hexiao.zhiyiyunhu.modules.aireport.controller;

import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportReconciliationService;
import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportService;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.CancelResponse;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.CreateReportRequest;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.ProgressView;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.ReportListItem;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.ReportView;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.ResultView;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.ReviewRequest;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.ReviewView;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.SaveInputRequest;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportDtos.SubmitResponse;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import com.hexiao.zhiyiyunhu.shared.PageQuery;
import com.hexiao.zhiyiyunhu.shared.PageResult;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {

    private final ReportService service;
    private final ReportReconciliationService reconciliation;
    private final PermissionChecker permissions;

    public ReportController(ReportService service, ReportReconciliationService reconciliation,
                            PermissionChecker permissions) {
        this.service = service;
        this.reconciliation = reconciliation;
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

    @PatchMapping("/{id}/input")
    public ApiResponse<Void> saveInput(@PathVariable Long id, @Valid @RequestBody SaveInputRequest request) {
        CurrentUserView user = permissions.requirePermission("report:create");
        service.saveInput(user, id, request);
        return ApiResponse.of(null);
    }

    @PostMapping("/{id}/revisions")
    public ApiResponse<Map<String, Integer>> createRevision(@PathVariable Long id,
                                                            @Valid @RequestBody SaveInputRequest request) {
        CurrentUserView user = permissions.requirePermission("report:create");
        int revision = service.createRevision(user, id, request);
        return ApiResponse.of(Map.of("revision", revision));
    }

    @PostMapping("/{id}/submit")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<SubmitResponse> submit(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("report:create");
        return ApiResponse.of(service.submit(user, id));
    }

    @PostMapping("/{id}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<SubmitResponse> retry(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("report:create");
        return ApiResponse.of(service.retry(user, id));
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<CancelResponse> cancel(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("report:create");
        CancelResponse response = service.cancel(user, id);
        // ReportService 的事务已结束后才做远端 HTTP；取消失败不改变本地终态。
        reconciliation.cancelRemote(response.jobId());
        return ApiResponse.of(response);
    }

    @GetMapping("/{id}/progress")
    public ApiResponse<ProgressView> progress(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("report:read");
        AiReport report = service.requireAccessible(user, id);
        return ApiResponse.of(reconciliation.progress(report));
    }

    @GetMapping("/{id}/result")
    public ApiResponse<ResultView> result(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("report:read");
        AiReport report = service.requireAccessible(user, id);
        reconciliation.progress(report);
        // 对账后重新鉴权并读取当前坐标，避免并发 revision/attempt 导致结果错位。
        AiReport current = service.requireAccessible(user, id);
        return ApiResponse.of(reconciliation.result(current));
    }

    @PostMapping("/{id}/reviews")
    public ApiResponse<Void> review(@PathVariable Long id, @Valid @RequestBody ReviewRequest request,
                                    @RequestParam(required = false) Integer expectedRevision,
                                    @RequestParam(required = false) Integer expectedAttempt,
                                    @RequestParam(required = false) Integer expectedResultVersion,
                                    @RequestParam(required = false) Integer expectedVersion) {
        CurrentUserView user = permissions.requirePermission("report:review");
        service.review(user, id, request.decision(), request.comment(),
                first(expectedRevision, request.expectedRevision()),
                first(expectedAttempt, request.expectedAttempt()),
                first(expectedResultVersion, request.expectedResultVersion()),
                first(expectedVersion, request.expectedVersion()));
        return ApiResponse.of(null);
    }

    @GetMapping("/{id}/reviews")
    public ApiResponse<List<ReviewView>> reviews(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("report:read");
        return ApiResponse.of(service.reviews(user, id));
    }

    private Integer first(Integer queryValue, Integer bodyValue) {
        return queryValue != null ? queryValue : bodyValue;
    }
}
