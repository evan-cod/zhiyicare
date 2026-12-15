package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.hexiao.zhiyiyunhu.modules.careplan.application.CarePlanService;
import com.hexiao.zhiyiyunhu.modules.careplan.domain.CareItem;
import com.hexiao.zhiyiyunhu.modules.careplan.domain.CarePlan;
import com.hexiao.zhiyiyunhu.modules.careplan.domain.CarePlanItem;
import com.hexiao.zhiyiyunhu.modules.careplan.infrastructure.CareItemMapper;
import com.hexiao.zhiyiyunhu.modules.careplan.infrastructure.CarePlanItemMapper;
import com.hexiao.zhiyiyunhu.modules.careplan.infrastructure.CarePlanMapper;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.identity.api.IdentityApi;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CarePlanReadAssemblyTest {
    @Test
    void planListLoadsResidentsItemsAndAssigneesInBatches() {
        CareItemMapper careItems = mock(CareItemMapper.class);
        CarePlanMapper plans = mock(CarePlanMapper.class);
        CarePlanItemMapper planItems = mock(CarePlanItemMapper.class);
        ResidentAccessApi access = mock(ResidentAccessApi.class);
        IdentityApi identity = mock(IdentityApi.class);
        CarePlanService service = new CarePlanService(careItems, plans, planItems, access,
                identity);
        CurrentUserView actor = new CurrentUserView(9L, "supervisor", "主管", List.of("SUPERVISOR"), List.of());
        var first = plan(101L, 11L, 2);
        var second = plan(102L, 12L, 1);
        when(access.canAccess(9L, true, 11L)).thenReturn(true);
        when(plans.selectList(any())).thenReturn(List.of(first, second));
        when(planItems.selectList(any())).thenReturn(List.of(planItem(201L, 101L, 31L, 7L),
                planItem(202L, 102L, 32L, 7L)));
        when(careItems.selectList(any())).thenReturn(List.of(item(31L, "翻身"), item(32L, "协助进食")));
        when(access.visibleNames(9L, true, List.of(11L, 12L))).thenReturn(Map.of(11L, "合成甲", 12L, "合成乙"));
        when(identity.activeDisplayNames(List.of(7L))).thenReturn(Map.of(7L, "合成护理员"));

        var result = service.listByResident(actor, 11L);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).items().get(0).assigneeName()).isEqualTo("合成护理员");
        assertThat(result.get(1).items().get(0).careItemName()).isEqualTo("协助进食");
        verify(access).visibleNames(9L, true, List.of(11L, 12L));
        verify(identity).activeDisplayNames(List.of(7L));
        verify(careItems, times(1)).selectList(any());
        verify(planItems, times(1)).selectList(any());
    }

    private CarePlan plan(long id, long residentId, int version) {
        CarePlan plan = new CarePlan();
        plan.setId(id);
        plan.setResidentId(residentId);
        plan.setVersionNo(version);
        plan.setStatus(CarePlan.DRAFT);
        return plan;
    }

    private CarePlanItem planItem(long id, long planId, long careItemId, long assigneeId) {
        CarePlanItem item = new CarePlanItem();
        item.setId(id);
        item.setPlanId(planId);
        item.setCareItemId(careItemId);
        item.setAssigneeId(assigneeId);
        item.setFrequency("每天");
        item.setTimeSlots("09:00");
        return item;
    }

    private CareItem item(long id, String name) {
        CareItem item = new CareItem();
        item.setId(id);
        item.setName(name);
        item.setStatus("ENABLED");
        return item;
    }
}
