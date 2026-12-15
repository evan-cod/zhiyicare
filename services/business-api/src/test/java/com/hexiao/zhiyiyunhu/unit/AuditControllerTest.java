package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.hexiao.zhiyiyunhu.modules.audit.application.AuditService;
import com.hexiao.zhiyiyunhu.modules.audit.controller.AuditController;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import org.junit.jupiter.api.Test;

class AuditControllerTest {

    @Test
    void auditReadPermissionIsCheckedBeforeAnyQuery() {
        AuditService service = mock(AuditService.class);
        PermissionChecker permissions = mock(PermissionChecker.class);
        when(permissions.requirePermission("audit:read"))
                .thenThrow(BusinessException.forbidden("synthetic-denied"));
        AuditController controller = new AuditController(service, permissions);

        assertThatThrownBy(() -> controller.list(null, null, null, null, null, null,
                null, null, null, null)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(service);
    }
}
