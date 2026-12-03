package com.hexiao.zhiyiyunhu.modules.dashboard.controller.internal;

import com.hexiao.zhiyiyunhu.modules.dashboard.application.DashboardService;
import com.hexiao.zhiyiyunhu.modules.dashboard.dto.DashboardDtos.Overview;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.identity.api.IdentityApi;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.util.List;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 业务工具：只看统计数字，不返回任何老人明细。
 * 用户身份由 Java 按 userId 重新解析，不信任请求体里的角色字段。
 */
@RestController
@RequestMapping("/internal/v1/ai/tools")
public class DashboardToolController {

    private final IdentityApi identityApi;
    private final DashboardService dashboardService;

    public DashboardToolController(IdentityApi identityApi, DashboardService dashboardService) {
        this.identityApi = identityApi;
        this.dashboardService = dashboardService;
    }

    @PostMapping("/dashboard")
    public ApiResponse<Overview> dashboard(@RequestBody ToolContext body) {
        CurrentUserView user = requireUser(body.userId());
        if (!user.hasPermission("dashboard:read")) {
            throw BusinessException.forbidden("当前账号没有统计查看权限");
        }
        return ApiResponse.of(dashboardService.overview(user));
    }

    public record ToolContext(Long userId, List<String> roles, Boolean supervisor,
                              List<Long> residentScope, String name, String status) {
    }

    private CurrentUserView requireUser(Long userId) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "缺少用户标识");
        }
        return identityApi.findUser(userId)
                .orElseThrow(() -> BusinessException.forbidden("用户不存在或已停用"));
    }
}
