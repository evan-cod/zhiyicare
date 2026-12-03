package com.hexiao.zhiyiyunhu.modules.resident.controller.internal;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.dashboard.controller.internal.DashboardToolController.ToolContext;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.identity.api.IdentityApi;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.modules.resident.domain.Resident;
import com.hexiao.zhiyiyunhu.modules.resident.infrastructure.ResidentMapper;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.util.List;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 业务工具：老人概况。
 * 只返回最少字段；身份证号等不返回；数据范围按分配关系过滤，越权结果为空而不是报错，
 * 避免通过错误信息探测档案是否存在。
 */
@RestController
@RequestMapping("/internal/v1/ai/tools")
public class ResidentToolController {

    private final IdentityApi identityApi;
    private final ResidentMapper residentMapper;
    private final ResidentAccessApi accessApi;

    public ResidentToolController(IdentityApi identityApi, ResidentMapper residentMapper,
                                  ResidentAccessApi accessApi) {
        this.identityApi = identityApi;
        this.residentMapper = residentMapper;
        this.accessApi = accessApi;
    }

    @PostMapping("/resident")
    public ApiResponse<List<ResidentBrief>> resident(@RequestBody ToolContext body) {
        CurrentUserView user = identityApi.findUser(body.userId())
                .orElseThrow(() -> BusinessException.forbidden("用户不存在或已停用"));
        if (!user.hasPermission("resident:read")) {
            throw BusinessException.forbidden("当前账号没有档案查看权限");
        }
        if (body.name() == null || body.name().isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "缺少姓名");
        }
        List<Long> scope = accessApi.scopedResidentIds(user.id(), user.isSupervisor());
        var query = Wrappers.<Resident>lambdaQuery()
                .like(Resident::getName, body.name().trim())
                .eq(Resident::getStatus, "ACTIVE")
                .orderByAsc(Resident::getName)
                .last("LIMIT 5");
        if (scope != null) {
            if (scope.isEmpty()) return ApiResponse.of(List.of());
            query.in(Resident::getId, scope);
        }
        return ApiResponse.of(residentMapper.selectList(query).stream()
                .map(r -> new ResidentBrief(r.getId(), r.getName(), r.getGender(), r.getCareLevel(),
                        r.getStatus(), maskPhone(r.getPhone())))
                .toList());
    }

    private String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) return null;
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    public record ResidentBrief(Long id, String name, String gender, String careLevel,
                                String status, String phoneMasked) {
    }
}
