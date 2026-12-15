package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportReconciliationService;
import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportService;
import com.hexiao.zhiyiyunhu.modules.aireport.controller.ReportController;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;

class ReportControllerContractTest {

    private ReportService service;
    private ReportReconciliationService reconciliation;
    private PermissionChecker permissions;
    private ReportController controller;

    @BeforeEach
    void setUp() {
        service = mock(ReportService.class);
        reconciliation = mock(ReportReconciliationService.class);
        permissions = mock(PermissionChecker.class);
        controller = new ReportController(service, reconciliation, permissions);
    }

    @Test
    void publicLifecycleRoutesExist() throws Exception {
        assertThat(ReportController.class.getMethod("retry", Long.class)
                .getAnnotation(PostMapping.class).value()).containsExactly("/{id}/retry");
        assertThat(ReportController.class.getMethod("cancel", Long.class)
                .getAnnotation(PostMapping.class).value()).containsExactly("/{id}/cancel");
        for (String method : List.of("progress", "result", "reviews")) {
            assertThat(ReportController.class.getMethod(method, Long.class)
                    .getAnnotation(GetMapping.class).value()).containsExactly("/{id}/" + method);
        }
    }

    @Test
    void permissionFailureHappensBeforeAnyBusinessOrAiCall() {
        when(permissions.requirePermission("report:read"))
                .thenThrow(BusinessException.forbidden("denied"));
        assertThatThrownBy(() -> controller.progress(1L)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> controller.result(1L)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> controller.reviews(1L)).isInstanceOf(BusinessException.class);

        when(permissions.requirePermission("report:create"))
                .thenThrow(BusinessException.forbidden("denied"));
        assertThatThrownBy(() -> controller.retry(1L)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> controller.cancel(1L)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(service, reconciliation);
    }

    @Test
    void residentScopeFailureAlsoPreventsReconciliation() {
        CurrentUserView actor = new CurrentUserView(8L, "caregiver", "护理员",
                List.of("CAREGIVER"), List.of("report:read"));
        when(permissions.requirePermission("report:read")).thenReturn(actor);
        when(service.requireAccessible(actor, 1L)).thenThrow(BusinessException.notFound("invisible"));

        assertThatThrownBy(() -> controller.progress(1L)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> controller.result(1L)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(reconciliation);
    }
}
