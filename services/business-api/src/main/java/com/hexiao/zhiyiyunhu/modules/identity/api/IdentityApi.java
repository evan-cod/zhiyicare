package com.hexiao.zhiyiyunhu.modules.identity.api;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 身份模块对其他模块公开的能力。其他模块不直接访问 identity 的 Mapper。 */
public interface IdentityApi {

    Optional<CurrentUserView> findUser(Long userId);

    /** 校验明文密码；失败返回空，不区分账号不存在与密码错误。 */
    Optional<CurrentUserView> authenticate(String username, String rawPassword);

    /** 列出某角色的全部启用账号（如所有护理员），用于分配下拉。 */
    List<CurrentUserView> listUsersByRole(String roleCode);

    /** 只读启用账号的显示名，不加载认证信息和权限。 */
    Map<Long, String> activeDisplayNames(List<Long> ids);

    void markLogin(Long userId);
}
