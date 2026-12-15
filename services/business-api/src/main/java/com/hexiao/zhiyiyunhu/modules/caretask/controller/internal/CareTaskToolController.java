package com.hexiao.zhiyiyunhu.modules.caretask.controller.internal;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.caretask.domain.CareTask;
import com.hexiao.zhiyiyunhu.modules.caretask.infrastructure.CareTaskMapper;
import com.hexiao.zhiyiyunhu.modules.dashboard.controller.internal.DashboardToolController.ToolContext;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.identity.api.IdentityApi;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** AI 业务工具：今日任务概况，只返回计数，不返回老人与任务明细。 */
@RestController
@RequestMapping("/internal/v1/ai/tools")
public class CareTaskToolController {

    private final IdentityApi identityApi;
    private final CareTaskMapper taskMapper;
    private final Clock clock;

    public CareTaskToolController(IdentityApi identityApi, CareTaskMapper taskMapper, Clock clock) {
        this.identityApi = identityApi;
        this.taskMapper = taskMapper;
        this.clock = clock;
    }

    @PostMapping("/care-tasks")
    public ApiResponse<Map<String, Object>> tasks(@RequestBody ToolContext body) {
        CurrentUserView user = identityApi.findUser(body.userId())
                .orElseThrow(() -> BusinessException.forbidden("用户不存在或已停用"));
        if (!user.hasPermission("care-task:read")) {
            throw BusinessException.forbidden("当前账号没有任务查看权限");
        }
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of("Asia/Shanghai")));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("date", today.toString());
        Map<String, Long> counts = new LinkedHashMap<>();
        for (String status : List.of("PENDING", "IN_PROGRESS", "COMPLETED", "CANCELLED")) {
            var query = Wrappers.<CareTask>lambdaQuery()
                    .eq(CareTask::getStatus, status)
                    .ge(CareTask::getWindowStart, today.atStartOfDay())
                    .lt(CareTask::getWindowStart, today.plusDays(1).atStartOfDay());
            if (!user.isSupervisor()) {
                query.eq(CareTask::getAssigneeId, user.id());
            }
            counts.put(status, taskMapper.selectCount(query));
        }
        result.put("counts", counts);
        result.put("scope", user.isSupervisor() ? "ALL" : "ASSIGNED");
        return ApiResponse.of(result);
    }
}
