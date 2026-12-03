package com.hexiao.zhiyiyunhu.modules.identity.controller;

import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.identity.api.IdentityApi;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final IdentityApi identityApi;
    private final PermissionChecker permissions;

    public UserController(IdentityApi identityApi, PermissionChecker permissions) {
        this.identityApi = identityApi;
        this.permissions = permissions;
    }

    /** 按角色列出启用账号，供分配护理员、任务改派等选择项使用。 */
    @GetMapping
    public ApiResponse<List<CurrentUserView>> list(@RequestParam(required = false) String role) {
        permissions.requireAnyRole("SUPERVISOR", "ADMIN");
        String roleCode = role == null || role.isBlank() ? "CAREGIVER" : role;
        return ApiResponse.of(identityApi.listUsersByRole(roleCode));
    }
}
