package com.hexiao.zhiyiyunhu.platform.security;

import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import org.springframework.stereotype.Component;

/** 功能权限与角色校验。前端隐藏按钮不构成授权，所有修改接口都要在服务端复核。 */
@Component
public class PermissionChecker {

    private final CurrentUserProvider currentUser;

    public PermissionChecker(CurrentUserProvider currentUser) {
        this.currentUser = currentUser;
    }

    public CurrentUserView user() {
        return currentUser.require();
    }

    public CurrentUserView requirePermission(String code) {
        CurrentUserView user = currentUser.require();
        if (!user.hasPermission(code)) {
            throw BusinessException.forbidden("缺少权限：" + code);
        }
        return user;
    }

    public CurrentUserView requireAnyRole(String... roleCodes) {
        CurrentUserView user = currentUser.require();
        for (String role : roleCodes) {
            if (user.hasRole(role)) {
                return user;
            }
        }
        throw BusinessException.forbidden("当前角色无权执行该操作");
    }

    public boolean hasPermission(String code) {
        return currentUser.currentUser().map(u -> u.hasPermission(code)).orElse(false);
    }
}
