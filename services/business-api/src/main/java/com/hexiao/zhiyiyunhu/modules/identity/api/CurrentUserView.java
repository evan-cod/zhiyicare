package com.hexiao.zhiyiyunhu.modules.identity.api;

import java.util.List;

/** 已认证用户视图，供其他模块做权限判断，不含凭据。 */
public record CurrentUserView(Long id, String username, String displayName, List<String> roles,
                              List<String> permissions) {

    public boolean hasRole(String code) {
        return roles.contains(code);
    }

    public boolean hasPermission(String code) {
        return permissions.contains(code);
    }

    public boolean isSupervisor() {
        return hasRole("SUPERVISOR");
    }

    public boolean isCaregiver() {
        return hasRole("CAREGIVER");
    }

    public boolean isAdmin() {
        return hasRole("ADMIN");
    }
}
