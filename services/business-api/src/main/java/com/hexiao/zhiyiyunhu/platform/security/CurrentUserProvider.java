package com.hexiao.zhiyiyunhu.platform.security;

import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.identity.api.IdentityApi;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** 当前请求的登录主体。权限与数据范围每次从身份模块重新解析，账号停用后立即失效。 */
@Component
public class CurrentUserProvider {

    private final IdentityApi identityApi;

    public CurrentUserProvider(IdentityApi identityApi) {
        this.identityApi = identityApi;
    }

    public Optional<AuthUser> principal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof AuthUser user)) {
            return Optional.empty();
        }
        return Optional.of(user);
    }

    public Optional<CurrentUserView> currentUser() {
        return principal().flatMap(p -> identityApi.findUser(p.userId()));
    }

    public CurrentUserView require() {
        return currentUser().orElseThrow(() -> new BusinessException(ErrorCode.AUTH_REQUIRED, "请先登录"));
    }

    public Long requireId() {
        return require().id();
    }
}
