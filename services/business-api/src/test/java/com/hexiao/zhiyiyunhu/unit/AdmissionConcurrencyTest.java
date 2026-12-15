package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.hexiao.zhiyiyunhu.modules.admission.application.AdmissionService;
import com.hexiao.zhiyiyunhu.modules.audit.api.AuditApi;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.careplan.api.CarePlanApi;
import com.hexiao.zhiyiyunhu.modules.caretask.api.CareTaskApi;
import com.hexiao.zhiyiyunhu.modules.admission.domain.ActiveResidency;
import com.hexiao.zhiyiyunhu.modules.admission.domain.AdmissionRecord;
import com.hexiao.zhiyiyunhu.modules.admission.domain.BedTransferRecord;
import com.hexiao.zhiyiyunhu.modules.admission.infrastructure.ActiveResidencyMapper;
import com.hexiao.zhiyiyunhu.modules.admission.infrastructure.AdmissionRecordMapper;
import com.hexiao.zhiyiyunhu.modules.admission.infrastructure.BedTransferRecordMapper;
import com.hexiao.zhiyiyunhu.modules.facility.api.FacilityApi;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.platform.redis.CacheInvalidationEvent;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

class AdmissionConcurrencyTest {

    private AdmissionRecordMapper admissionMapper;
    private ActiveResidencyMapper residencyMapper;
    private BedTransferRecordMapper transferMapper;
    private FacilityApi facilityApi;
    private ResidentAccessApi accessApi;
    private CarePlanApi carePlanApi;
    private CareTaskApi careTaskApi;
    private AuditApi auditApi;
    private ApplicationEventPublisher events;
    private AdmissionService service;

    @BeforeEach
    void setUp() {
        admissionMapper = mock(AdmissionRecordMapper.class);
        residencyMapper = mock(ActiveResidencyMapper.class);
        transferMapper = mock(BedTransferRecordMapper.class);
        facilityApi = mock(FacilityApi.class);
        accessApi = mock(ResidentAccessApi.class);
        carePlanApi = mock(CarePlanApi.class);
        careTaskApi = mock(CareTaskApi.class);
        auditApi = mock(AuditApi.class);
        events = mock(ApplicationEventPublisher.class);
        service = new AdmissionService(admissionMapper, residencyMapper, transferMapper,
                facilityApi, accessApi, carePlanApi, careTaskApi, auditApi,
                Clock.fixed(Instant.parse("2026-12-05T00:00:00Z"), ZoneOffset.UTC), events);
    }

    @Test
    void unknownResidentReturns404InsteadOfForeignKeyFailure() {
        when(accessApi.lockResidentStatus(99L)).thenReturn(null);

        assertThatThrownBy(() -> service.admit(1L, 99L, 8L, null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("老人档案不存在");
        verifyNoInteractions(facilityApi);
    }

    @Test
    void readmissionRestoresActiveResidentStatus() {
        when(accessApi.lockResidentStatus(99L)).thenReturn("LEFT");
        when(facilityApi.findEnabledBed(8L)).thenReturn(Optional.of(new FacilityApi.BedRef(8L, "A-1")));
        when(residencyMapper.insert(any(ActiveResidency.class))).thenReturn(1);
        when(accessApi.transitionResidentStatus(99L, "LEFT", "ACTIVE")).thenReturn(true);

        assertThatCode(() -> service.admit(1L, 99L, 8L, null)).doesNotThrowAnyException();
        verify(accessApi).transitionResidentStatus(99L, "LEFT", "ACTIVE");
        verify(events).publishEvent(any(CacheInvalidationEvent.class));
    }

    @Test
    void transferRejectsLostUpdateAndDoesNotAppendHistory() {
        AdmissionRecord record = activeAdmission();
        ActiveResidency residency = activeResidency();
        when(admissionMapper.lockById(5L)).thenReturn(record);
        when(residencyMapper.lockByAdmissionId(5L)).thenReturn(residency);
        when(facilityApi.findEnabledBed(9L)).thenReturn(Optional.of(new FacilityApi.BedRef(9L, "A-2")));
        when(residencyMapper.updateById(residency)).thenReturn(0);

        assertThatThrownBy(() -> service.transfer(1L, 5L, 9L, "测试"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("其他操作更新");
        verify(transferMapper, never()).insert(any(BedTransferRecord.class));
        verify(events, never()).publishEvent(any());
    }

    @Test
    void dischargeLocksBothRowsBeforeChangingState() {
        AdmissionRecord record = activeAdmission();
        ActiveResidency residency = activeResidency();

        when(admissionMapper.lockById(5L)).thenReturn(record);
        when(residencyMapper.lockByAdmissionId(5L)).thenReturn(residency);
        when(accessApi.lockActiveResident(record.getResidentId())).thenReturn(true);
        when(carePlanApi.hasActivePlan(record.getResidentId())).thenReturn(false);
        when(careTaskApi.countOpenTasks(record.getResidentId())).thenReturn(0L);
        when(admissionMapper.updateById(record)).thenReturn(1);
        when(residencyMapper.deleteById(residency.getId())).thenReturn(1);
        when(accessApi.transitionResidentStatus(record.getResidentId(), "ACTIVE", "LEFT")).thenReturn(true);

        service.discharge(actor(), 5L, "合成退住");

        assertThat(record.getStatus()).isEqualTo(AdmissionRecord.STATUS_DISCHARGED);
        verify(accessApi).transitionResidentStatus(record.getResidentId(), "ACTIVE", "LEFT");
        verify(admissionMapper).lockById(5L);
        verify(residencyMapper).lockByAdmissionId(5L);
        verify(auditApi).success(actor(), AuditApi.Action.ADMISSION_DISCHARGE, AuditApi.ObjectType.ADMISSION,
                5L, 99L, new AuditApi.Metadata(null, null, "ACTIVE", "DISCHARGED"));
    }

    @Test
    void dischargeStopsWhenResidentWasAlreadyMarkedLeft() {
        var record = activeAdmission();
        when(admissionMapper.lockById(5L)).thenReturn(record);
        when(residencyMapper.lockByAdmissionId(5L)).thenReturn(activeResidency());
        when(accessApi.lockActiveResident(99L)).thenReturn(false);
        assertThatThrownBy(() -> service.discharge(actor(), 5L, null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("状态已变化");
        verifyNoInteractions(carePlanApi, careTaskApi);
        verify(admissionMapper, never()).updateById(any(AdmissionRecord.class));
    }

    @Test
    void dischargeRequiresActivePlanToBeArchived() {
        var record = activeAdmission();
        when(admissionMapper.lockById(5L)).thenReturn(record);
        when(residencyMapper.lockByAdmissionId(5L)).thenReturn(activeResidency());
        when(accessApi.lockActiveResident(99L)).thenReturn(true);
        when(carePlanApi.hasActivePlan(99L)).thenReturn(true);
        assertThatThrownBy(() -> service.discharge(actor(), 5L, null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("归档");
        verify(admissionMapper, never()).updateById(any(AdmissionRecord.class));
        verify(residencyMapper, never()).deleteById(7L);
    }

    @Test
    void dischargeRequiresOpenTasksToBeResolved() {
        var record = activeAdmission();
        when(admissionMapper.lockById(5L)).thenReturn(record);
        when(residencyMapper.lockByAdmissionId(5L)).thenReturn(activeResidency());
        when(accessApi.lockActiveResident(99L)).thenReturn(true);
        when(carePlanApi.hasActivePlan(99L)).thenReturn(false);
        when(careTaskApi.countOpenTasks(99L)).thenReturn(2L);
        assertThatThrownBy(() -> service.discharge(actor(), 5L, null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("未完成");
        verify(admissionMapper, never()).updateById(any(AdmissionRecord.class));
        verify(residencyMapper, never()).deleteById(7L);
    }

    private CurrentUserView actor() {
        return new CurrentUserView(1L, "supervisor", "主管", java.util.List.of("SUPERVISOR"),
                java.util.List.of("admission:manage", "audit:read"));
    }

    private AdmissionRecord activeAdmission() {
        AdmissionRecord record = new AdmissionRecord();
        record.setId(5L);
        record.setResidentId(99L);
        record.setStatus(AdmissionRecord.STATUS_ACTIVE);
        return record;
    }

    private ActiveResidency activeResidency() {
        ActiveResidency residency = new ActiveResidency();
        residency.setId(7L);
        residency.setAdmissionId(5L);
        residency.setResidentId(99L);
        residency.setBedId(8L);
        return residency;
    }
}
