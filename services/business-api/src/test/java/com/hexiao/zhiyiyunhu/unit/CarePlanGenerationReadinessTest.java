package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.hexiao.zhiyiyunhu.modules.careplan.application.CarePlanService;
import com.hexiao.zhiyiyunhu.modules.careplan.domain.CareItem;
import com.hexiao.zhiyiyunhu.modules.careplan.dto.CarePlanDtos.CreatePlanRequest;
import com.hexiao.zhiyiyunhu.modules.careplan.dto.CarePlanDtos.PlanItemInput;
import com.hexiao.zhiyiyunhu.modules.careplan.dto.CarePlanDtos.UpdateDraftRequest;
import com.hexiao.zhiyiyunhu.modules.careplan.domain.CarePlan;
import com.hexiao.zhiyiyunhu.modules.careplan.domain.CarePlanItem;
import com.hexiao.zhiyiyunhu.modules.careplan.infrastructure.CareItemMapper;
import com.hexiao.zhiyiyunhu.modules.careplan.infrastructure.CarePlanItemMapper;
import com.hexiao.zhiyiyunhu.modules.careplan.infrastructure.CarePlanMapper;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.identity.api.IdentityApi;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CarePlanGenerationReadinessTest {
    private final CareItemMapper careItems = mock(CareItemMapper.class);
    private final CarePlanMapper plans = mock(CarePlanMapper.class);
    private final CarePlanItemMapper items = mock(CarePlanItemMapper.class);
    private final ResidentAccessApi residentAccess = mock(ResidentAccessApi.class);
    private final IdentityApi identity = mock(IdentityApi.class);
    private final CarePlanService service = new CarePlanService(careItems, plans, items, residentAccess,
            identity);

    @BeforeEach
    void resetMocks() {
        reset(careItems, plans, items, residentAccess, identity);
        CarePlan plan = new CarePlan();
        plan.setId(31L);
        plan.setResidentId(11L);
        plan.setStatus(CarePlan.ACTIVE);
        when(plans.lockById(31L)).thenReturn(plan);
        when(items.selectList(any())).thenReturn(List.of(planItem(41L, 51L, 7L)));
    }

    @Test
    void careItemReferencedByAnActivePlanCannotBeDisabled() {
        CareItem active = new CareItem();
        active.setId(51L);
        active.setStatus("ENABLED");
        when(careItems.lockById(51L)).thenReturn(active);
        when(items.countActivePlanReferences(51L)).thenReturn(1L);

        assertThatThrownBy(() -> service.setCareItemStatus(51L, "DISABLED"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("先归档");
        assertThat(active.getStatus()).isEqualTo("ENABLED");
        verify(careItems, never()).updateById(active);
    }

    @Test
    void anArchivedPlanCannotGenerate() {
        when(plans.lockById(31L)).thenReturn(archivedPlan());
        assertThat(service.lockAndValidatePlanForGeneration(31L, 11L)).isFalse();
        verifyNoInteractions(items, careItems, identity);
    }

    @Test
    void aDisabledPlanItemCannotGenerateTasks() {
        CareItem disabled = new CareItem();
        disabled.setId(51L);
        disabled.setStatus("DISABLED");
        when(careItems.lockById(51L)).thenReturn(disabled);

        assertThatThrownBy(() -> service.lockAndValidatePlanForGeneration(31L, 11L))
                .isInstanceOf(BusinessException.class).hasMessageContaining("已停用");
        verifyNoInteractions(identity);
    }

    @Test
    void aPlanCannotGenerateForACaregiverWhoseResidentAssignmentEnded() {
        CareItem enabled = new CareItem();
        enabled.setId(51L);
        enabled.setStatus("ENABLED");
        when(careItems.lockById(51L)).thenReturn(enabled);
        when(identity.findUser(7L)).thenReturn(Optional.of(
                new CurrentUserView(7L, "synthetic-caregiver", "合成护理员", List.of("CAREGIVER"), List.of())));
        when(residentAccess.canAccess(7L, false, 11L)).thenReturn(false);

        assertThatThrownBy(() -> service.lockAndValidatePlanForGeneration(31L, 11L))
                .isInstanceOf(BusinessException.class).hasMessageContaining("不再分配");
    }

    @Test
    void inactiveCareItemCannotBeAddedToANewDraft() {
        CurrentUserView supervisor = supervisor();
        when(residentAccess.lockActiveResident(11L)).thenReturn(true);
        when(residentAccess.canAccess(9L, true, 11L)).thenReturn(true);
        when(plans.selectList(any())).thenReturn(List.of());
        CareItem disabled = new CareItem();
        disabled.setId(51L);
        disabled.setStatus("DISABLED");
        when(careItems.lockById(51L)).thenReturn(disabled);
        var request = new CreatePlanRequest(11L, java.time.LocalDate.of(2026,12,15), null,
                null, List.of(new PlanItemInput(51L, "每天", "09:00", null, null, null, null)));

        assertThatThrownBy(() -> service.createDraft(supervisor, request))
                .isInstanceOf(BusinessException.class).hasMessageContaining("已停用");
        verify(plans, never()).insert(any(CarePlan.class));
    }

    @Test
    void staleOrMissingPlanVersionCannotModifyDraft() {
        CurrentUserView supervisor = supervisor();
        CarePlan draft = new CarePlan();
        draft.setId(31L);
        draft.setResidentId(11L);
        draft.setStatus(CarePlan.DRAFT);
        draft.setVersion(4);
        when(plans.selectById(31L)).thenReturn(draft);
        when(plans.lockById(31L)).thenReturn(draft);
        when(residentAccess.canAccess(9L, true, 11L)).thenReturn(true);
        when(residentAccess.lockActiveResident(11L)).thenReturn(true);

        assertThatThrownBy(() -> service.updateDraft(supervisor, 31L,
                new UpdateDraftRequest(null, null, null, null, null)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("必须提供 version");
        assertThatThrownBy(() -> service.updateDraft(supervisor, 31L,
                new UpdateDraftRequest(null, null, null, null, 3)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("计划已被他人修改");
        verify(plans, never()).updateById(any(CarePlan.class));
    }

    @Test
    void publishingDraftWithNewlyDisabledItemIsRejected() {
        CurrentUserView supervisor = supervisor();
        CarePlan draft = new CarePlan();
        draft.setId(31L);
        draft.setResidentId(11L);
        draft.setStatus(CarePlan.DRAFT);
        draft.setStartDate(java.time.LocalDate.of(2026, 12, 15));
        draft.setEndDate(java.time.LocalDate.of(2026, 12, 31));
        when(plans.selectById(31L)).thenReturn(draft);
        when(plans.lockById(31L)).thenReturn(draft);
        when(residentAccess.canAccess(9L, true, 11L)).thenReturn(true);
        when(residentAccess.lockActiveResident(11L)).thenReturn(true);
        CareItem disabled = new CareItem();
        disabled.setId(51L);
        disabled.setStatus("DISABLED");
        when(careItems.lockById(51L)).thenReturn(disabled);

        assertThatThrownBy(() -> service.publish(supervisor, 31L))
                .isInstanceOf(BusinessException.class).hasMessageContaining("已停用");
        verify(plans, never()).updateById(any(CarePlan.class));
    }

    private CurrentUserView supervisor() {
        return new CurrentUserView(9L, "synthetic-supervisor", "合成主管", List.of("SUPERVISOR"), List.of());
    }

    private CarePlan archivedPlan() {
        CarePlan plan = new CarePlan();
        plan.setId(31L);
        plan.setResidentId(11L);
        plan.setStatus(CarePlan.ARCHIVED);
        return plan;
    }

    private CarePlanItem planItem(long id, long careItemId, long assigneeId) {
        CarePlanItem item = new CarePlanItem();
        item.setId(id);
        item.setCareItemId(careItemId);
        item.setAssigneeId(assigneeId);
        item.setTimeSlots("09:00");
        return item;
    }
}
