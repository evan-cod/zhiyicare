package com.hexiao.zhiyiyunhu.modules.identity.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.identity.api.IdentityApi;
import com.hexiao.zhiyiyunhu.modules.identity.domain.SysUser;
import com.hexiao.zhiyiyunhu.modules.identity.infrastructure.UserMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.Optional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IdentityService implements IdentityApi {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public IdentityService(UserMapper userMapper, PasswordEncoder passwordEncoder, Clock clock) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    @Override
    public Optional<CurrentUserView> findUser(Long userId) {
        SysUser user = userMapper.selectById(userId);
        return user == null || !user.isActive() ? Optional.empty() : Optional.of(toView(user));
    }

    @Override
    public Optional<CurrentUserView> authenticate(String username, String rawPassword) {
        SysUser user = userMapper.selectOne(Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, username));
        // 即使账号不存在也执行一次哈希比较，避免通过响应时间区分账号是否存在
        String hash = user == null ? "$2a$10$invalidinvalidinvalidinvalidinvalidinvalidinvalidinvalidin" : user.getPasswordHash();
        boolean matches = passwordEncoder.matches(rawPassword, hash);
        if (user == null || !matches || !user.isActive()) {
            return Optional.empty();
        }
        return Optional.of(toView(user));
    }

    @Override
    public List<CurrentUserView> listUsersByRole(String roleCode) {
        return userMapper.selectList(Wrappers.<SysUser>lambdaQuery()
                        .eq(SysUser::getStatus, "ACTIVE")
                        .inSql(SysUser::getId,
                                "SELECT ur.user_id FROM sys_user_role ur JOIN sys_role r ON r.id = ur.role_id WHERE r.code = '"
                                        + roleCode.replace("'", "") + "'"))
                .stream().map(this::toView).toList();
    }

    @Override
    @Transactional
    public void markLogin(Long userId) {
        SysUser update = new SysUser();
        update.setId(userId);
        update.setLastLoginAt(LocalDateTime.now(clock));
        userMapper.updateById(update);
    }

    @Override
    public Map<Long, String> activeDisplayNames(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return userMapper.selectList(Wrappers.<SysUser>lambdaQuery()
                        .select(SysUser::getId, SysUser::getDisplayName)
                        .in(SysUser::getId, ids).eq(SysUser::getStatus, "ACTIVE"))
                .stream().collect(Collectors.toMap(SysUser::getId, SysUser::getDisplayName));
    }

    private CurrentUserView toView(SysUser user) {
        return new CurrentUserView(user.getId(), user.getUsername(), user.getDisplayName(),
                userMapper.selectRoleCodes(user.getId()), userMapper.selectPermissionCodes(user.getId()));
    }
}
