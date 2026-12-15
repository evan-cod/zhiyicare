package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.audit.api.AuditApi;
import com.hexiao.zhiyiyunhu.modules.audit.api.AuditApi.Action;
import com.hexiao.zhiyiyunhu.modules.audit.api.AuditApi.Metadata;
import com.hexiao.zhiyiyunhu.modules.audit.api.AuditApi.ObjectType;
import com.hexiao.zhiyiyunhu.modules.careplan.api.CarePlanApi;
import com.hexiao.zhiyiyunhu.modules.caretask.application.CareTaskService;
import com.hexiao.zhiyiyunhu.modules.caretask.domain.CareTask;
import com.hexiao.zhiyiyunhu.modules.caretask.infrastructure.CareTaskMapper;
import com.hexiao.zhiyiyunhu.modules.caretask.infrastructure.CareTaskRecordMapper;
import com.hexiao.zhiyiyunhu.modules.facility.application.FacilityService;
import com.hexiao.zhiyiyunhu.modules.facility.domain.Bed;
import com.hexiao.zhiyiyunhu.modules.facility.dto.FacilityDtos.CreateBuildingRequest;
import com.hexiao.zhiyiyunhu.modules.facility.infrastructure.BedMapper;
import com.hexiao.zhiyiyunhu.modules.facility.infrastructure.BuildingMapper;
import com.hexiao.zhiyiyunhu.modules.facility.infrastructure.FloorMapper;
import com.hexiao.zhiyiyunhu.modules.facility.infrastructure.RoomMapper;
import com.hexiao.zhiyiyunhu.modules.facility.api.BedOccupancyPort;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.identity.api.IdentityApi;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.modules.resident.application.ResidentService;
import com.hexiao.zhiyiyunhu.modules.resident.domain.Resident;
import com.hexiao.zhiyiyunhu.modules.resident.dto.ResidentDtos.CreateResidentRequest;
import com.hexiao.zhiyiyunhu.modules.resident.dto.ResidentDtos.UpdateResidentRequest;
import com.hexiao.zhiyiyunhu.modules.resident.infrastructure.ResidentAssignmentMapper;
import com.hexiao.zhiyiyunhu.modules.resident.infrastructure.ResidentMapper;
import com.hexiao.zhiyiyunhu.platform.redis.ResidentTaskLock;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

class AuditInstrumentationTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void residentCreateAuditsOnlyIdVersionAndStatus() throws Exception {
        ResidentMapper residents = mock(ResidentMapper.class);
        ResidentAssignmentMapper assignments = mock(ResidentAssignmentMapper.class);
        AuditApi audit = mock(AuditApi.class);
        when(residents.selectCount(any())).thenReturn(0L);
        when(assignments.selectList(any())).thenReturn(List.of());
        when(residents.insert(any(Resident.class))).thenAnswer(invocation -> {
            Resident resident = invocation.getArgument(0);
            resident.setId(41L);
            resident.setVersion(0);
            return 1;
        });
        ResidentService service = new ResidentService(residents, assignments, mock(ResidentAccessApi.class),
                mock(IdentityApi.class), mock(ApplicationEventPublisher.class), audit, Clock.fixed(Instant.parse("2026-12-05T00:00:00Z"), ZoneOffset.UTC));
        CurrentUserView actor = user(2, "SUPERVISOR");
        CreateResidentRequest request = new CreateResidentRequest("Synthetic Resident", "OTHER", null,
                "SYNTHETIC-ID-CARD", null, "Synthetic Contact", null, null, null,
                "synthetic-health-note", "synthetic-allergy-note");

        service.create(actor, request);

        ArgumentCaptor<Metadata> metadata = ArgumentCaptor.forClass(Metadata.class);
        verify(audit).success(eq(actor), eq(Action.RESIDENT_CREATE), eq(ObjectType.RESIDENT),
                eq(41L), eq(41L), metadata.capture());
        assertThat(metadata.getValue().toVersion()).isZero();
        assertThat(metadata.getValue().toStatus()).isEqualTo("ACTIVE");
        assertThat(json.writeValueAsString(metadata.getValue()))
                .doesNotContain("Synthetic Resident", "SYNTHETIC-ID-CARD", "Synthetic Contact",
                        "synthetic-health-note", "synthetic-allergy-note");
    }

    @Test
    void residentOptimisticLockZeroRowsReturns409AndSkipsSuccessAudit() {
        ResidentMapper residents = mock(ResidentMapper.class);
        ResidentAssignmentMapper assignments = mock(ResidentAssignmentMapper.class);
        ResidentAccessApi access = mock(ResidentAccessApi.class);
        AuditApi audit = mock(AuditApi.class);
        Resident existing = resident(41, 3);
        when(residents.selectById(41L)).thenReturn(existing);
        when(access.canAccess(2L, true, 41L)).thenReturn(true);
        when(residents.updateById(existing)).thenReturn(0);
        ResidentService service = new ResidentService(residents, assignments, access,
                mock(IdentityApi.class), mock(ApplicationEventPublisher.class), audit,
                Clock.fixed(Instant.parse("2026-12-05T00:00:00Z"), ZoneOffset.UTC));
        UpdateResidentRequest request = new UpdateResidentRequest("Synthetic Updated Name", null,
                null, null, null, null, null, null, null, "synthetic-note", null, 3);

        assertThatThrownBy(() -> service.update(user(2, "SUPERVISOR"), 41L, request))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VERSION_CONFLICT));
        verifyNoInteractions(audit);
    }

    @Test
    void careTaskCompleteHasTransactionAndExcludesResultAndNoteFromAudit() throws Exception {
        CareTaskMapper tasks = mock(CareTaskMapper.class);
        CareTaskRecordMapper records = mock(CareTaskRecordMapper.class);
        AuditApi audit = mock(AuditApi.class);
        CareTask task = task(55, 41, 7);
        when(tasks.selectById(55L)).thenReturn(task);
        when(tasks.updateById(task)).thenAnswer(invocation -> {
            task.setVersion(task.getVersion() + 1);
            return 1;
        });
        CareTaskService service = careTaskService(tasks, records, audit);
        CurrentUserView actor = user(7, "CAREGIVER");

        service.complete(actor, 55L, "synthetic-result", "synthetic-private-note");

        ArgumentCaptor<Metadata> metadata = ArgumentCaptor.forClass(Metadata.class);
        verify(audit).success(eq(actor), eq(Action.CARE_TASK_COMPLETE), eq(ObjectType.CARE_TASK),
                eq(55L), eq(41L), metadata.capture());
        assertThat(metadata.getValue().fromVersion()).isEqualTo(2);
        assertThat(metadata.getValue().toVersion()).isEqualTo(3);
        assertThat(metadata.getValue().fromStatus()).isEqualTo("IN_PROGRESS");
        assertThat(metadata.getValue().toStatus()).isEqualTo("COMPLETED");
        assertThat(json.writeValueAsString(metadata.getValue()))
                .doesNotContain("synthetic-result", "synthetic-private-note", "result", "note");
        Transactional transactional = CareTaskService.class.getMethod("complete", CurrentUserView.class,
                Long.class, String.class, String.class).getAnnotation(Transactional.class);
        assertThat(transactional).isNotNull();
        assertThat(transactional.propagation()).isEqualTo(Propagation.REQUIRED);
    }

    @Test
    void careTaskOptimisticLockZeroRowsRollsBackWithoutRecordOrSuccessAudit() {
        CareTaskMapper tasks = mock(CareTaskMapper.class);
        CareTaskRecordMapper records = mock(CareTaskRecordMapper.class);
        ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
        AuditApi audit = mock(AuditApi.class);
        CareTask task = task(55, 41, 7);
        when(tasks.selectById(55L)).thenReturn(task);
        when(tasks.updateById(task)).thenReturn(0);
        CareTaskService service = careTaskService(tasks, records, events, audit);

        assertThatThrownBy(() -> service.complete(user(7, "CAREGIVER"), 55L,
                "synthetic-result", "synthetic-note"))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VERSION_CONFLICT));
        verify(records, never()).insert(any(com.hexiao.zhiyiyunhu.modules.caretask.domain.CareTaskRecord.class));
        verifyNoInteractions(audit);
        verifyNoInteractions(events);
    }

    @Test
    void facilityConfigurationAuditOmitsNamesAndCodes() throws Exception {
        BuildingMapper buildings = mock(BuildingMapper.class);
        AuditApi audit = mock(AuditApi.class);
        when(buildings.insert(any(com.hexiao.zhiyiyunhu.modules.facility.domain.Building.class))).thenAnswer(invocation -> {
            com.hexiao.zhiyiyunhu.modules.facility.domain.Building building = invocation.getArgument(0);
            building.setId(10L);
            return 1;
        });
        FacilityService service = facilityService(buildings, mock(BedMapper.class), mock(BedOccupancyPort.class), audit);

        service.createBuilding(user(1, "ADMIN"),
                new CreateBuildingRequest("Synthetic Building Name", "SYNTHETIC-CODE", 1));

        ArgumentCaptor<Metadata> metadata = ArgumentCaptor.forClass(Metadata.class);
        verify(audit).success(eq(user(1, "ADMIN")), eq(Action.FACILITY_CONFIG_CREATE),
                eq(ObjectType.BUILDING), eq(10L), eq(null), metadata.capture());
        assertThat(metadata.getValue().toStatus()).isEqualTo("ENABLED");
        assertThat(json.writeValueAsString(metadata.getValue()))
                .doesNotContain("Synthetic Building Name", "SYNTHETIC-CODE");
    }

    @Test
    void bedStatusAuditContainsOnlyControlledTransition() {
        BedMapper beds = mock(BedMapper.class);
        BedOccupancyPort occupancy = mock(BedOccupancyPort.class);
        AuditApi audit = mock(AuditApi.class);
        Bed bed = new Bed();
        bed.setId(9L);
        bed.setStatus(Bed.STATUS_ENABLED);
        when(beds.selectById(9L)).thenReturn(bed);
        when(occupancy.isOccupied(9L)).thenReturn(false);
        when(beds.updateById(bed)).thenReturn(1);
        FacilityService service = facilityService(mock(BuildingMapper.class), beds, occupancy, audit);
        CurrentUserView actor = user(1, "ADMIN");

        service.setBedStatus(actor, 9L, Bed.STATUS_DISABLED);

        ArgumentCaptor<Metadata> metadata = ArgumentCaptor.forClass(Metadata.class);
        verify(audit).success(eq(actor), eq(Action.BED_STATUS_CHANGE), eq(ObjectType.BED),
                eq(9L), eq(null), metadata.capture());
        assertThat(metadata.getValue().fromStatus()).isEqualTo("ENABLED");
        assertThat(metadata.getValue().toStatus()).isEqualTo("DISABLED");
    }

    private CareTaskService careTaskService(CareTaskMapper tasks, CareTaskRecordMapper records, AuditApi audit) {
        return careTaskService(tasks, records, mock(ApplicationEventPublisher.class), audit);
    }

    private CareTaskService careTaskService(CareTaskMapper tasks, CareTaskRecordMapper records,
                                            ApplicationEventPublisher events, AuditApi audit) {
        IdentityApi identity = mock(IdentityApi.class);
        when(identity.findUser(7L)).thenReturn(Optional.empty());
        ResidentAccessApi scope = mock(ResidentAccessApi.class);
        when(scope.canAccess(7L, false, 41L)).thenReturn(true);
        when(scope.lockActiveResident(41L)).thenReturn(true);
        return new CareTaskService(tasks, records, mock(CarePlanApi.class), scope,
                identity, mock(ResidentTaskLock.class),
                mock(PlatformTransactionManager.class),
                Clock.fixed(Instant.parse("2026-12-05T02:00:00Z"), ZoneOffset.UTC), events, audit);
    }

    private FacilityService facilityService(BuildingMapper buildings, BedMapper beds,
                                            BedOccupancyPort occupancy, AuditApi audit) {
        return new FacilityService(buildings, mock(FloorMapper.class), mock(RoomMapper.class), beds,
                occupancy, mock(ResidentAccessApi.class), mock(JdbcTemplate.class), audit);
    }

    private static CareTask task(long id, long residentId, long actorId) {
        CareTask task = new CareTask();
        task.setId(id);
        task.setResidentId(residentId);
        task.setAssigneeId(actorId);
        task.setCareItemId(3L);
        task.setStatus(CareTask.IN_PROGRESS);
        task.setVersion(2);
        return task;
    }

    private static Resident resident(long id, int version) {
        Resident resident = new Resident();
        resident.setId(id);
        resident.setName("Synthetic Existing Name");
        resident.setStatus(Resident.STATUS_ACTIVE);
        resident.setVersion(version);
        return resident;
    }

    private static CurrentUserView user(long id, String role) {
        return new CurrentUserView(id, "synthetic-user-" + id, "Synthetic User " + id,
                List.of(role), List.of("audit:read"));
    }
}
