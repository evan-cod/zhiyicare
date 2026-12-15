package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;

import com.hexiao.zhiyiyunhu.modules.identity.domain.SysRole;
import com.hexiao.zhiyiyunhu.modules.identity.infrastructure.IdentitySeeder;
import java.lang.reflect.Field;
import java.util.Map;
import org.junit.jupiter.api.Test;

class IdentitySeederRoleTest {
    @Test
    void supervisorDoesNotRegainTaskExecutionPermissionOnApplicationRestart() throws Exception {
        Field field = IdentitySeeder.class.getDeclaredField("ROLE_PERMISSIONS");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<String, String[]> grants = (Map<String, String[]>) field.get(null);

        assertThat(grants.get(SysRole.SUPERVISOR)).doesNotContain("care-task:execute");
        assertThat(grants.get(SysRole.CAREGIVER)).contains("care-task:execute");
    }
}
