package com.hexiao.zhiyiyunhu.platform.security;

import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import java.io.Serializable;

/** 存于 Spring Session 的登录主体。只保存标识，权限每次请求从数据库解析，避免撤权后继续生效。 */
public record AuthUser(Long userId, String username) implements Serializable {

    public static AuthUser of(CurrentUserView view) {
        return new AuthUser(view.id(), view.username());
    }
}
