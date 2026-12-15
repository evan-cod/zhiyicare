package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hexiao.zhiyiyunhu.modules.audit.api.AuditApi;
import com.hexiao.zhiyiyunhu.modules.careplan.api.CarePlanApi;
import com.hexiao.zhiyiyunhu.modules.caretask.application.CareTaskService;
import com.hexiao.zhiyiyunhu.modules.caretask.infrastructure.CareTaskMapper;
import com.hexiao.zhiyiyunhu.modules.caretask.domain.CareTask;
import com.hexiao.zhiyiyunhu.modules.caretask.domain.CareTaskRecord;
import com.hexiao.zhiyiyunhu.modules.caretask.infrastructure.CareTaskRecordMapper;
import com.hexiao.zhiyiyunhu.modules.dashboard.application.DashboardService;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.identity.api.IdentityApi;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.platform.redis.ResidentTaskLock;
import com.hexiao.zhiyiyunhu.platform.redis.ScopedCache;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

class WorkbenchAccessTest {
    private final CareTaskMapper tasks = mock(CareTaskMapper.class);
    private final CareTaskRecordMapper records = mock(CareTaskRecordMapper.class);
    private final CarePlanApi plans = mock(CarePlanApi.class);
    private final ResidentAccessApi scope = mock(ResidentAccessApi.class);
    private final IdentityApi people = mock(IdentityApi.class);
    private final AuditApi audit = mock(AuditApi.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-14T16:01:00Z"), ZoneOffset.UTC);
    private final CareTaskService service = new CareTaskService(tasks, records, plans, scope, people,
            mock(ResidentTaskLock.class), mock(PlatformTransactionManager.class), clock,
            mock(ApplicationEventPublisher.class), audit);
    private final CurrentUserView supervisor = user(9L, "SUPERVISOR");
    private final CurrentUserView caregiver = user(7L, "CAREGIVER");

    @Test
    void revokedAssignmentHidesListDetailAndExecutionEvenWhenStillAssignedToTask() {
        when(tasks.selectById(1L)).thenReturn(task(1L));
        assertThat(service.list(caregiver, null, null, null, null, true, 1, 30).total()).isZero();
        verifyNoInteractions(tasks);
        assertThatThrownBy(() -> service.detail(caregiver, 1L)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.start(caregiver, 1L)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.complete(caregiver, 1L, "NORMAL", null)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(records, audit);
    }

    @Test
    void departedResidentCannotStartLegacyOpenTask() {
        var task = task(1L);
        when(tasks.selectById(1L)).thenReturn(task);
        when(scope.canAccess(7L, false, 11L)).thenReturn(true);
        when(scope.lockActiveResident(11L)).thenReturn(false);
        assertThatThrownBy(() -> service.start(caregiver, 1L)).isInstanceOf(BusinessException.class);
        verify(tasks, never()).updateById(task);
        verifyNoInteractions(records, audit);
    }

    @Test
    void departedResidentTaskCannotBeReopenedOrReassigned() {
        var task = task(1L);
        task.setStatus(CareTask.CANCELLED);
        when(tasks.selectById(1L)).thenReturn(task);
        when(scope.canAccess(9L, true, 11L)).thenReturn(true);
        when(scope.lockActiveResident(11L)).thenReturn(false);
        assertThatThrownBy(() -> service.reopen(supervisor, 1L)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.reassign(supervisor, 1L, 8L)).isInstanceOf(BusinessException.class);
        verify(tasks, never()).updateById(task);
        verifyNoInteractions(people, records, audit);
    }

    @Test
    void supervisorCannotExecuteEvenWithLegacySessionPermissionAndMatchingOwner() {
        var task = task(1L);
        task.setAssigneeId(supervisor.id());
        when(tasks.selectById(1L)).thenReturn(task);
        assertThatThrownBy(() -> service.start(supervisor, 1L)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(records, audit);
    }

    @Test
    void reassignRequiresActiveScopeAndSuccessfulVersionUpdateBeforeWritingAudit() {
        var task = task(1L);
        when(tasks.selectById(1L)).thenReturn(task);
        when(scope.canAccess(9L, true, 11L)).thenReturn(true);
        when(scope.lockActiveResident(11L)).thenReturn(true);
        when(people.findUser(8L)).thenReturn(Optional.of(user(8L, "CAREGIVER")));
        assertThatThrownBy(() -> service.reassign(supervisor, 1L, 8L)).isInstanceOf(BusinessException.class);
        verify(tasks, never()).updateById(task);
        when(scope.canAccess(8L, false, 11L)).thenReturn(true);
        assertThatThrownBy(() -> service.reassign(supervisor, 1L, 8L)).isInstanceOfSatisfying(
                BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.VERSION_CONFLICT));
        verifyNoInteractions(records, audit);
        task.setAssigneeId(7L);
        when(tasks.updateById(task)).thenReturn(1);
        assertThat(service.reassign(supervisor, 1L, 8L).assigneeId()).isEqualTo(8L);
        verify(records).insert(any(CareTaskRecord.class));
        verify(audit).success(eq(supervisor), eq(AuditApi.Action.CARE_TASK_REASSIGN),
                eq(AuditApi.ObjectType.CARE_TASK), eq(1L), eq(11L), any());
    }

    @Test
    void oneBatchPerNameSourceForRepeatedTaskRows() {
        Page<CareTask> page = new Page<>(1, 30, 2);
        page.setRecords(List.of(task(1L), task(2L)));
        when(tasks.selectPage(any(Page.class), any())).thenReturn(page);
        when(scope.visibleNames(9L, true, List.of(11L))).thenReturn(Map.of(11L, "合成档案"));
        var result = service.list(supervisor, null, null, null, null, true, 1, 30);
        assertThat(result.items()).hasSize(2).allMatch(t -> "合成档案".equals(t.residentName()));
        verify(scope).visibleNames(9L, true, List.of(11L));
        verify(people).activeDisplayNames(List.of(7L));
        verify(plans).itemNames(List.of(3L));
        verifyNoMoreInteractions(people, plans);
    }

    @ParameterizedTest
    @CsvSource({"false, 已离开", "true, 已归档"})
    void generationStopsIfResidentLeftOrPlanWasArchived(boolean residentActive, String reason) {
        PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
        when(tx.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        ResidentTaskLock lock = mock(ResidentTaskLock.class);
        when(lock.tryAcquire(eq(11L), any(Duration.class))).thenReturn("owner");
        when(plans.requireActivePlanForTasks(31L)).thenReturn(new CarePlanApi.TaskPlan(
                31L, 11L, LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 15)));
        when(plans.taskItems(31L)).thenReturn(List.of(new CarePlanApi.TaskPlanItem(
                41L, 3L, null, null, "09:00", 7L)));
        when(scope.canAccess(9L, true, 11L)).thenReturn(true);
        when(scope.visibleNames(9L, true, List.of(11L))).thenReturn(Map.of(11L, "合成档案"));
        when(scope.lockActiveResident(11L)).thenReturn(residentActive);
        if (residentActive) when(plans.lockAndValidatePlanForGeneration(31L, 11L)).thenReturn(false);
        CareTaskService guarded = new CareTaskService(tasks, records, plans, scope, people, lock, tx, clock,
                mock(ApplicationEventPublisher.class), audit);

        var result = guarded.generate(supervisor, 31L, LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 15));

        assertThat(result.totalFailed()).isEqualTo(1);
        assertThat(result.results().get(0).errorCode()).isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION.name());
        assertThat(result.results().get(0).message()).contains(reason);
        verify(tasks, never()).insert(any(CareTask.class));
        verify(scope).lockActiveResident(11L);
        verify(plans, times(residentActive ? 1 : 0)).lockAndValidatePlanForGeneration(31L, 11L);
        verify(lock).release(11L, "owner");
    }

    @Test
    void adminAggregatesAreIsolatedAndCacheKeyUsesLocalDayAndCurrentAssignment() {
        var sql = mock(NamedParameterJdbcTemplate.class);
        var cache = mock(ScopedCache.class);
        var dashboard = new DashboardService(sql, cache, clock, scope);
        assertThatThrownBy(() -> dashboard.system(caregiver)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> dashboard.overview(user(8L, "ADMIN"))).isInstanceOf(BusinessException.class);
        verifyNoInteractions(sql, cache);
        when(scope.scopedResidentIds(7L, false)).thenReturn(List.of(10L)).thenReturn(List.of());
        dashboard.charts(caregiver, 99);
        dashboard.charts(caregiver, 31);
        var keys = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(cache, times(2)).get(keys.capture(), any(), any());
        assertThat(keys.getAllValues()).doesNotHaveDuplicates().allMatch(k -> k.contains("2026-12-15") && k.endsWith(":31"));
    }

    private CurrentUserView user(long id, String role) {
        return new CurrentUserView(id, "test", "测试", List.of(role), List.of("care-task:execute"));
    }

    private CareTask task(long id) {
        CareTask task = new CareTask();
        task.setId(id);
        task.setCareItemId(3L);
        task.setResidentId(11L);
        task.setAssigneeId(7L);
        task.setStatus(CareTask.PENDING);
        task.setVersion(1);
        return task;
    }
}
