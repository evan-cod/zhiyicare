package com.hexiao.zhiyiyunhu.modules.identity.infrastructure;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.identity.domain.SysPermission;
import com.hexiao.zhiyiyunhu.modules.identity.domain.SysRole;
import com.hexiao.zhiyiyunhu.modules.identity.domain.SysUser;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 首次启动初始化角色、权限与演示账号。
 * 演示账号密码来自配置，正式部署必须替换；这里不使用真实老人数据。
 * 已存在的记录不会被覆盖，可重复执行。
 */
@Component
@ConditionalOnProperty(prefix = "zyyh.seed", name = "enabled", havingValue = "true", matchIfMissing = true)
public class IdentitySeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(IdentitySeeder.class);

    private static final Map<String, String[]> ROLE_PERMISSIONS = new LinkedHashMap<>();
    private static final Map<String, String> PERMISSION_NAMES = new LinkedHashMap<>();

    static {
        PERMISSION_NAMES.put("system:manage", "系统配置管理");
        PERMISSION_NAMES.put("user:manage", "账号与角色管理");
        PERMISSION_NAMES.put("audit:read", "审计查看");
        PERMISSION_NAMES.put("resident:read", "老人档案查看");
        PERMISSION_NAMES.put("resident:write", "老人档案维护");
        PERMISSION_NAMES.put("assignment:manage", "护理员分配");
        PERMISSION_NAMES.put("assessment:read", "入住评估查看");
        PERMISSION_NAMES.put("assessment:write", "入住评估填写");
        PERMISSION_NAMES.put("facility:read", "床位结构查看");
        PERMISSION_NAMES.put("facility:manage", "床位结构配置");
        PERMISSION_NAMES.put("admission:read", "入住信息查看");
        PERMISSION_NAMES.put("admission:manage", "入住转床退住管理");
        PERMISSION_NAMES.put("care-plan:read", "护理计划查看");
        PERMISSION_NAMES.put("care-plan:manage", "护理计划维护");
        PERMISSION_NAMES.put("care-task:read", "护理任务查看");
        PERMISSION_NAMES.put("care-task:create", "护理任务生成");
        PERMISSION_NAMES.put("care-task:execute", "护理任务执行");
        PERMISSION_NAMES.put("care-task:manage", "护理任务分配取消");
        PERMISSION_NAMES.put("dashboard:read", "首页统计查看");
        PERMISSION_NAMES.put("knowledge:read", "知识库查看");
        PERMISSION_NAMES.put("knowledge:manage", "知识库发布管理");
        PERMISSION_NAMES.put("report:read", "报告查看");
        PERMISSION_NAMES.put("report:create", "报告上传分析");
        PERMISSION_NAMES.put("report:review", "报告审核");
        PERMISSION_NAMES.put("ai:chat", "AI 问答");

        // 管理员只做账号与系统配置；不授予 resident/facility:read 等老人业务查看权，
        // 避免通过床位布局、报告或 AI 查询间接获得老人数据。需要时由主管另行分配主管角色。
        ROLE_PERMISSIONS.put(SysRole.ADMIN, new String[]{
                "system:manage", "user:manage", "audit:read",
                "facility:manage", "knowledge:manage"});

        ROLE_PERMISSIONS.put(SysRole.SUPERVISOR, new String[]{
                "resident:read", "resident:write", "assignment:manage",
                "assessment:read", "assessment:write",
                "facility:read", "facility:manage",
                "admission:read", "admission:manage",
                "care-plan:read", "care-plan:manage",
                "care-task:read", "care-task:create", "care-task:execute", "care-task:manage",
                "dashboard:read", "knowledge:read", "knowledge:manage",
                "report:read", "report:create", "report:review", "ai:chat", "audit:read"});

        ROLE_PERMISSIONS.put(SysRole.CAREGIVER, new String[]{
                "resident:read", "assessment:read", "facility:read", "admission:read",
                "care-plan:read", "care-task:read", "care-task:execute",
                "dashboard:read", "knowledge:read", "report:read", "report:create", "ai:chat",
                "audit:read"});
    }

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final UserMapper userMapper;

    public IdentitySeeder(JdbcTemplate jdbc, PasswordEncoder passwordEncoder, UserMapper userMapper) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.userMapper = userMapper;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seedPermissions();
        seedRoles();
        seedDemoUsers();
    }

    private void seedPermissions() {
        PERMISSION_NAMES.forEach((code, name) -> {
            Integer exists = jdbc.queryForObject("SELECT COUNT(*) FROM sys_permission WHERE code = ?", Integer.class, code);
            if (exists == null || exists == 0) {
                String module = code.split(":")[0];
                jdbc.update("INSERT INTO sys_permission(code, name, module) VALUES (?,?,?)", code, name, module);
            }
        });
    }

    private void seedRoles() {
        Map<String, String> names = Map.of(
                SysRole.ADMIN, "系统管理员",
                SysRole.SUPERVISOR, "护理主管",
                SysRole.CAREGIVER, "护理员");
        names.forEach((code, name) -> {
            Integer exists = jdbc.queryForObject("SELECT COUNT(*) FROM sys_role WHERE code = ?", Integer.class, code);
            if (exists == null || exists == 0) {
                jdbc.update("INSERT INTO sys_role(code, name) VALUES (?,?)", code, name);
            }
        });
        ROLE_PERMISSIONS.forEach((roleCode, perms) -> {
            Long roleId = jdbc.queryForObject("SELECT id FROM sys_role WHERE code = ?", Long.class, roleCode);
            for (String perm : perms) {
                jdbc.update("""
                        INSERT IGNORE INTO sys_role_permission(role_id, permission_id)
                        SELECT ?, id FROM sys_permission WHERE code = ?""", roleId, perm);
            }
        });
    }

    private void seedDemoUsers() {
        createUserIfAbsent("admin", "系统管理员", SysRole.ADMIN, "Admin@123456");
        createUserIfAbsent("supervisor", "护理主管·示范", SysRole.SUPERVISOR, "Super@123456");
        createUserIfAbsent("caregiver", "护理员·示范", SysRole.CAREGIVER, "Care@123456");
    }

    private void createUserIfAbsent(String username, String displayName, String roleCode, String rawPassword) {
        Long count = userMapper.selectCount(Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, username));
        if (count != null && count > 0) {
            return;
        }
        jdbc.update("INSERT INTO sys_user(username, password_hash, display_name, status) VALUES (?,?,?,'ACTIVE')",
                username, passwordEncoder.encode(rawPassword), displayName);
        Long userId = jdbc.queryForObject("SELECT id FROM sys_user WHERE username = ?", Long.class, username);
        Long roleId = jdbc.queryForObject("SELECT id FROM sys_role WHERE code = ?", Long.class, roleCode);
        jdbc.update("INSERT INTO sys_user_role(user_id, role_id) VALUES (?,?)", userId, roleId);
        log.info("已创建演示账号 {}（角色 {}），首次登录后请更换密码", username, roleCode);
    }
}
