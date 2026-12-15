package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.audit.api.AuditApi.Action;
import com.hexiao.zhiyiyunhu.modules.audit.api.AuditApi.Metadata;
import com.hexiao.zhiyiyunhu.modules.audit.api.AuditApi.ObjectType;
import com.hexiao.zhiyiyunhu.modules.audit.application.AuditService;
import com.hexiao.zhiyiyunhu.modules.audit.domain.AuditEvent;
import com.hexiao.zhiyiyunhu.modules.audit.dto.AuditDtos.AuditEventQuery;
import com.hexiao.zhiyiyunhu.modules.audit.dto.AuditDtos.AuditEventView;
import com.hexiao.zhiyiyunhu.modules.audit.infrastructure.persistence.AuditEventMapper;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.shared.PageResult;
import com.hexiao.zhiyiyunhu.shared.RequestId;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

class AuditServiceTest {

    private AuditEventMapper mapper;
    private ResidentAccessApi access;
    private AuditService service;

    @BeforeEach
    void setUp() {
        mapper = mock(AuditEventMapper.class);
        access = mock(ResidentAccessApi.class);
        service = new AuditService(mapper, access, new ObjectMapper());
    }

    @Test
    void adminOnlyGetsNullResidentSystemAndSharedFacilityObjects() {
        stubPage();

        service.search(user(1, "ADMIN"), query(null, null, null));

        QueryWrapper<AuditEvent> query = capturedQuery();
        assertThat(query.getSqlSegment()).contains("resident_id IS NULL");
        assertThat(query.getParamNameValuePairs().values())
                .contains("USER", "ROLE", "SYSTEM_CONFIG", "BUILDING", "BED")
                .doesNotContain("RESIDENT", "CARE_TASK");
    }

    @Test
    void supervisorGetsResidentAndFacilityButNotIdentityOrSystemConfiguration() {
        stubPage();

        service.search(user(2, "SUPERVISOR"), query(null, null, null));

        QueryWrapper<AuditEvent> query = capturedQuery();
        assertThat(query.getParamNameValuePairs().values())
                .contains("RESIDENT", "CARE_TASK", "AI_REPORT", "BUILDING", "BED")
                .doesNotContain("USER", "ROLE", "SYSTEM_CONFIG");
        assertThat(query.getSqlSegment()).doesNotContain("actor_id =");
    }

    @Test
    void caregiverIsRestrictedToSelfAndCurrentActiveAssignments() {
        when(access.scopedResidentIds(7L, false)).thenReturn(List.of(41L, 42L));
        stubPage();

        service.search(user(7, "CAREGIVER"), query("CARE_TASK", 7L, 41L));

        QueryWrapper<AuditEvent> query = capturedQuery();
        assertThat(query.getSqlSegment())
                .contains("actor_id =")
                .contains("resident_id IS NOT NULL")
                .contains("resident_id IN");
        assertThat(query.getParamNameValuePairs().values())
                .contains(7L, 41L, 42L, "CARE_TASK")
                .doesNotContain("USER", "SYSTEM_CONFIG", "BUILDING");
    }

    @Test
    void caregiverCannotExpandScopeWithForgedActorOrResidentFilters() {
        when(access.scopedResidentIds(7L, false)).thenReturn(List.of(41L));

        PageResult<AuditEventView> otherActor = service.search(
                user(7, "CAREGIVER"), query(null, 99L, 41L));
        PageResult<AuditEventView> otherResident = service.search(
                user(7, "CAREGIVER"), query(null, 7L, 42L));

        assertThat(otherActor.items()).isEmpty();
        assertThat(otherActor.total()).isZero();
        assertThat(otherResident.items()).isEmpty();
        verifyNoInteractions(mapper);
    }

    @Test
    void multipleRolesProduceAuthorizationUnionAndFiltersStillNarrowIt() {
        when(access.scopedResidentIds(7L, false)).thenReturn(List.of(41L));
        stubPage();

        service.search(user(7, "ADMIN", "SUPERVISOR", "CAREGIVER"), query(null, 7L, null));

        QueryWrapper<AuditEvent> query = capturedQuery();
        assertThat(query.getSqlSegment()).contains(" OR ").contains("actor_id =");
        assertThat(query.getParamNameValuePairs().values())
                .contains("USER", "RESIDENT", "BUILDING", 7L, 41L);
    }

    @Test
    void unknownObjectTypeIsDeniedByDefault() {
        PageResult<AuditEventView> result = service.search(
                user(2, "SUPERVISOR"), query("UNREGISTERED_OBJECT", null, null));

        assertThat(result.items()).isEmpty();
        verifyNoInteractions(mapper);
    }

    @Test
    void stableOrderRfc3339AndStringIdsAreReturned() {
        AuditEvent event = event();
        stubPage(event);

        AuditEventQuery request = new AuditEventQuery(null, null, null, null, null,
                null, null, null, 2L, 500L);
        PageResult<AuditEventView> result = service.search(user(2, "SUPERVISOR"), request);

        assertThat(result.size()).isEqualTo(100);
        assertThat(result.page()).isEqualTo(2);
        AuditEventView view = result.items().get(0);
        assertThat(view.id()).isEqualTo("9007199254740993");
        assertThat(view.actorId()).isEqualTo("7");
        assertThat(view.objectId()).isEqualTo("55");
        assertThat(view.residentId()).isEqualTo("41");
        assertThat(view.createdAt()).isEqualTo("2026-12-05T10:20:30.123Z");
        assertThat(view.detail().fromVersion()).isEqualTo(2);
        assertThat(view.detail().toStatus()).isEqualTo("COMPLETED");
        assertThat(capturedQuery().getSqlSegment()).contains("ORDER BY created_at DESC,id DESC");
    }

    @Test
    void legacyFreeTextOrUnknownDetailFieldsAreNeverReturned() {
        AuditEvent event = event();
        event.setDetail("{\"name\":\"synthetic-name\",\"note\":\"synthetic-private-note\"}");
        stubPage(event);

        AuditEventView view = service.search(user(2, "SUPERVISOR"), query(null, null, null))
                .items().get(0);

        assertThat(view.detail().fromVersion()).isNull();
        assertThat(view.detail().toVersion()).isNull();
        assertThat(view.detail().fromStatus()).isNull();
        assertThat(view.detail().toStatus()).isNull();
    }

    @Test
    void metadataRejectsFreeTextInsteadOfSmugglingItThroughStatus() {
        assertThatThrownBy(() -> new Metadata(null, null, "synthetic private note", "ACTIVE"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Metadata(-1, 2, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void successUsesServerActorAndTraceAndRequiresBusinessTransaction() throws Exception {
        CurrentUserView actor = user(7, "CAREGIVER");
        RequestId.set("synthetic-trace-0001");
        try {
            service.success(actor, Action.CARE_TASK_COMPLETE, ObjectType.CARE_TASK, 55L, 41L,
                    new Metadata(2, 3, "IN_PROGRESS", "COMPLETED"));
        } finally {
            RequestId.clear();
        }

        ArgumentCaptor<AuditEvent> event = ArgumentCaptor.forClass(AuditEvent.class);
        verify(mapper).insert(event.capture());
        assertThat(event.getValue().getActorId()).isEqualTo(7);
        assertThat(event.getValue().getTraceId()).isEqualTo("synthetic-trace-0001");
        assertThat(event.getValue().getResult()).isEqualTo("SUCCESS");
        assertThat(event.getValue().getDetail())
                .contains("fromVersion")
                .doesNotContain(actor.displayName(), actor.username(), "note", "report");
        Transactional transactional = AuditService.class.getMethod("success", CurrentUserView.class,
                Action.class, ObjectType.class, Long.class, Long.class, Metadata.class)
                .getAnnotation(Transactional.class);
        assertThat(transactional).isNotNull();
        assertThat(transactional.propagation()).isEqualTo(Propagation.MANDATORY);
    }

    @Test
    void residentBindingCannotBeOmittedOrAttachedToSharedFacility() {
        CurrentUserView actor = user(2, "SUPERVISOR");

        assertThatThrownBy(() -> service.success(actor, Action.RESIDENT_UPDATE, ObjectType.RESIDENT,
                41L, null, Metadata.empty())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.success(actor, Action.BED_STATUS_CHANGE, ObjectType.BED,
                9L, 41L, Metadata.empty())).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(mapper);
    }

    private void stubPage(AuditEvent... events) {
        when(mapper.selectPage(any(), any())).thenAnswer(invocation -> {
            Page<AuditEvent> page = invocation.getArgument(0);
            page.setRecords(List.of(events));
            page.setTotal(events.length);
            return page;
        });
    }

    private QueryWrapper<AuditEvent> capturedQuery() {
        @SuppressWarnings({"rawtypes", "unchecked"})
        ArgumentCaptor<QueryWrapper<AuditEvent>> captor = ArgumentCaptor.forClass((Class) QueryWrapper.class);
        verify(mapper).selectPage(any(), captor.capture());
        QueryWrapper<AuditEvent> query = captor.getValue();
        // 触发 MergeSegments 展开嵌套条件后再读取其参数，和真实 Mapper 执行顺序一致。
        query.getSqlSegment();
        return query;
    }

    private static AuditEvent event() {
        AuditEvent event = new AuditEvent();
        event.setId(9007199254740993L);
        event.setActorId(7L);
        event.setAction(Action.CARE_TASK_COMPLETE.name());
        event.setObjectType(ObjectType.CARE_TASK.name());
        event.setObjectId("55");
        event.setResidentId(41L);
        event.setResult("SUCCESS");
        event.setDetail("{\"fromVersion\":2,\"toVersion\":3,"
                + "\"fromStatus\":\"IN_PROGRESS\",\"toStatus\":\"COMPLETED\"}");
        event.setTraceId("synthetic-trace");
        event.setCreatedAt(LocalDateTime.of(2026, 12, 5, 10, 20, 30, 123_000_000));
        return event;
    }

    private static AuditEventQuery query(String objectType, Long actorId, Long residentId) {
        return new AuditEventQuery(null, objectType, null, null, residentId, actorId,
                null, null, null, null);
    }

    private static CurrentUserView user(long id, String... roles) {
        return new CurrentUserView(id, "synthetic-user-" + id, "Synthetic User " + id,
                List.of(roles), List.of("audit:read"));
    }
}
