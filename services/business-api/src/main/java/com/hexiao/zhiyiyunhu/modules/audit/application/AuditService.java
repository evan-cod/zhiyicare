package com.hexiao.zhiyiyunhu.modules.audit.application;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.audit.api.AuditApi;
import com.hexiao.zhiyiyunhu.modules.audit.domain.AuditEvent;
import com.hexiao.zhiyiyunhu.modules.audit.dto.AuditDtos.AuditEventQuery;
import com.hexiao.zhiyiyunhu.modules.audit.dto.AuditDtos.AuditEventView;
import com.hexiao.zhiyiyunhu.modules.audit.infrastructure.persistence.AuditEventMapper;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.PageQuery;
import com.hexiao.zhiyiyunhu.shared.PageResult;
import com.hexiao.zhiyiyunhu.shared.RequestId;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 审计追加与按角色数据范围查询。 */
@Service
public class AuditService implements AuditApi {

    private static final Set<ObjectType> RESIDENT_TYPES = Collections.unmodifiableSet(EnumSet.of(
            ObjectType.RESIDENT, ObjectType.RESIDENT_ASSIGNMENT, ObjectType.ADMISSION,
            ObjectType.ASSESSMENT, ObjectType.CARE_PLAN, ObjectType.CARE_TASK, ObjectType.AI_REPORT));
    private static final Set<ObjectType> FACILITY_TYPES = Collections.unmodifiableSet(EnumSet.of(
            ObjectType.BUILDING, ObjectType.FLOOR, ObjectType.ROOM, ObjectType.BED));
    private static final Set<ObjectType> SYSTEM_TYPES = Collections.unmodifiableSet(EnumSet.of(
            ObjectType.USER, ObjectType.ROLE, ObjectType.SYSTEM_CONFIG));
    private static final Set<ObjectType> ADMIN_TYPES = union(SYSTEM_TYPES, FACILITY_TYPES);
    private static final Set<ObjectType> SUPERVISOR_TYPES = union(RESIDENT_TYPES, FACILITY_TYPES);
    private static final Set<String> RESULTS = Set.of("SUCCESS", "DENIED", "FAILED");

    private final AuditEventMapper auditMapper;
    private final ResidentAccessApi residentAccessApi;
    private final ObjectMapper objectMapper;

    public AuditService(AuditEventMapper auditMapper, ResidentAccessApi residentAccessApi,
                        ObjectMapper objectMapper) {
        this.auditMapper = auditMapper;
        this.residentAccessApi = residentAccessApi;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void success(CurrentUserView actor, Action action, ObjectType objectType, Long objectId,
                        Long residentId, Metadata metadata) {
        if (actor == null || actor.id() == null) {
            throw new IllegalArgumentException("审计 actor 必须来自服务端已认证用户");
        }
        if (action == null || objectType == null) {
            throw new IllegalArgumentException("审计 action 和 objectType 必须使用受控类型");
        }
        if (objectId != null && objectId <= 0) {
            throw new IllegalArgumentException("审计 objectId 必须是正数 ID");
        }
        if (residentId != null && residentId <= 0) {
            throw new IllegalArgumentException("审计 residentId 必须是正数 ID");
        }
        if (!validObjectFor(action, objectType)) {
            throw new IllegalArgumentException("审计 action 与 objectType 组合不合法");
        }
        if (RESIDENT_TYPES.contains(objectType) && residentId == null) {
            throw new IllegalArgumentException("老人业务审计必须绑定 residentId");
        }
        if (!RESIDENT_TYPES.contains(objectType) && residentId != null) {
            throw new IllegalArgumentException("系统或共享设施审计不能绑定 residentId");
        }

        AuditEvent event = new AuditEvent();
        event.setActorId(actor.id());
        event.setAction(action.name());
        event.setObjectType(objectType.name());
        event.setObjectId(objectId == null ? null : objectId.toString());
        event.setResidentId(residentId);
        event.setResult("SUCCESS");
        event.setDetail(serialize(metadata == null ? Metadata.empty() : metadata));
        String traceId = RequestId.current();
        event.setTraceId(traceId == null || traceId.isBlank() ? null : traceId);
        auditMapper.insert(event);
    }

    public PageResult<AuditEventView> search(CurrentUserView actor, AuditEventQuery rawQuery) {
        AuditEventQuery query = rawQuery == null
                ? new AuditEventQuery(null, null, null, null, null, null, null, null, null, null)
                : rawQuery;
        PageQuery pageQuery = PageQuery.of(query.page(), query.size());
        if (actor == null || actor.id() == null) {
            return empty(pageQuery);
        }

        Action action = parseAction(query.action());
        String result = parseResult(query.result());
        ObjectType requestedType = parseObjectType(query.objectType());
        if (hasText(query.objectType()) && requestedType == null) {
            // 未登记对象不作为通配符处理，也不泄露其记录是否存在。
            return empty(pageQuery);
        }
        LocalDateTime from = parseTime(query.from(), "from");
        LocalDateTime to = parseTime(query.to(), "to");
        if (from != null && to != null && from.isAfter(to)) {
            throw BusinessException.invalid("审计查询 from 不能晚于 to");
        }

        boolean admin = actor.isAdmin();
        boolean supervisor = actor.isSupervisor();
        boolean caregiver = actor.isCaregiver();
        List<Long> activeResidents = List.of();
        if (caregiver) {
            List<Long> scoped = residentAccessApi.scopedResidentIds(actor.id(), false);
            if (scoped != null) {
                activeResidents = List.copyOf(new LinkedHashSet<>(scoped));
            }
            // 护理员伪造他人 actorId 或越界 residentId 只能得到空集，不能扩展角色并集。
            if (activeResidents.isEmpty()
                    || (query.actorId() != null && !actor.id().equals(query.actorId()))
                    || (query.residentId() != null && !activeResidents.contains(query.residentId()))) {
                caregiver = false;
            }
        }

        if (requestedType != null) {
            admin = admin && ADMIN_TYPES.contains(requestedType);
            supervisor = supervisor && SUPERVISOR_TYPES.contains(requestedType);
            caregiver = caregiver && RESIDENT_TYPES.contains(requestedType);
        }
        if (!admin && !supervisor && !caregiver) {
            return empty(pageQuery);
        }

        QueryWrapper<AuditEvent> wrapper = new QueryWrapper<>();
        wrapper.eq(action != null, "action", action == null ? null : action.name())
                .eq(requestedType != null, "object_type", requestedType == null ? null : requestedType.name())
                .eq(query.objectId() != null, "object_id",
                        query.objectId() == null ? null : query.objectId().toString())
                .eq(result != null, "result", result)
                .eq(query.residentId() != null, "resident_id", query.residentId())
                .eq(query.actorId() != null, "actor_id", query.actorId())
                .ge(from != null, "created_at", from)
                .le(to != null, "created_at", to);

        final boolean adminBranch = admin;
        final boolean supervisorBranch = supervisor;
        final boolean caregiverBranch = caregiver;
        final List<Long> caregiverResidents = activeResidents;
        wrapper.and(scope -> {
            if (adminBranch) {
                scope.nested(adminScope -> adminScope.isNull("resident_id")
                        .in("object_type", names(ADMIN_TYPES)));
            }
            if (supervisorBranch) {
                if (adminBranch) {
                    scope.or();
                }
                scope.nested(supervisorScope -> supervisorScope.in("object_type", names(SUPERVISOR_TYPES)));
            }
            if (caregiverBranch) {
                if (adminBranch || supervisorBranch) {
                    scope.or();
                }
                scope.nested(caregiverScope -> caregiverScope
                        .eq("actor_id", actor.id())
                        .isNotNull("resident_id")
                        .in("resident_id", caregiverResidents)
                        .in("object_type", names(RESIDENT_TYPES)));
            }
        });
        // created_at 精度相同或数据库时间并列时，以 id 保证跨页顺序稳定。
        wrapper.orderByDesc("created_at", "id");

        Page<AuditEvent> page = auditMapper.selectPage(
                new Page<>(pageQuery.page(), pageQuery.size()), wrapper);
        List<AuditEventView> items = page.getRecords().stream().map(this::toView).toList();
        return PageResult.of(items, pageQuery.page(), pageQuery.size(), page.getTotal());
    }

    private boolean validObjectFor(Action action, ObjectType objectType) {
        return switch (action) {
            case RESIDENT_CREATE, RESIDENT_UPDATE -> objectType == ObjectType.RESIDENT;
            case ADMISSION_DISCHARGE -> objectType == ObjectType.ADMISSION;
            case CARE_TASK_START, CARE_TASK_COMPLETE, CARE_TASK_CANCEL, CARE_TASK_REOPEN,
                    CARE_TASK_REASSIGN, CARE_TASK_CORRECTION -> objectType == ObjectType.CARE_TASK;
            case FACILITY_CONFIG_CREATE -> FACILITY_TYPES.contains(objectType);
            case BED_STATUS_CHANGE -> objectType == ObjectType.BED;
        };
    }

    private PageResult<AuditEventView> empty(PageQuery page) {
        return PageResult.of(List.of(), page.page(), page.size(), 0);
    }

    private AuditEventView toView(AuditEvent event) {
        return new AuditEventView(string(event.getId()), string(event.getActorId()), event.getAction(),
                event.getObjectType(), event.getObjectId(), string(event.getResidentId()), event.getResult(),
                deserializeMetadata(event.getDetail()), event.getTraceId(), rfc3339(event.getCreatedAt()));
    }

    private String serialize(Metadata metadata) {
        try {
            return objectMapper.writeValueAsString(metadata);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("审计元数据无法序列化", ex);
        }
    }

    private Metadata deserializeMetadata(String detail) {
        if (detail == null || detail.isBlank()) {
            return Metadata.empty();
        }
        try {
            Metadata value = objectMapper.readerFor(Metadata.class)
                    .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .readValue(detail);
            return value == null ? Metadata.empty() : value;
        } catch (JsonProcessingException | IllegalArgumentException ex) {
            // V10 之前或其他来源的自由文本绝不能经查询接口原样外泄。
            return Metadata.empty();
        }
    }

    private Action parseAction(String raw) {
        if (!hasText(raw)) {
            return null;
        }
        try {
            return Action.valueOf(raw.trim());
        } catch (IllegalArgumentException ex) {
            throw BusinessException.invalid("审计 action 不是受控类型");
        }
    }

    private ObjectType parseObjectType(String raw) {
        if (!hasText(raw)) {
            return null;
        }
        try {
            return ObjectType.valueOf(raw.trim());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private String parseResult(String raw) {
        if (!hasText(raw)) {
            return null;
        }
        String value = raw.trim();
        if (!RESULTS.contains(value)) {
            throw BusinessException.invalid("审计 result 取值不合法");
        }
        return value;
    }

    private LocalDateTime parseTime(String raw, String field) {
        if (!hasText(raw)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(raw.trim(), DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                    .withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException ex) {
            throw BusinessException.invalid("审计查询 " + field + " 必须是 RFC3339 时间");
        }
    }

    private String rfc3339(LocalDateTime value) {
        return value == null ? null
                : DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(value.atOffset(ZoneOffset.UTC));
    }

    private static List<String> names(Set<ObjectType> types) {
        return types.stream().map(Enum::name).toList();
    }

    private static Set<ObjectType> union(Set<ObjectType> left, Set<ObjectType> right) {
        EnumSet<ObjectType> result = EnumSet.copyOf(left);
        result.addAll(right);
        return Collections.unmodifiableSet(result);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String string(Long value) {
        return value == null ? null : value.toString();
    }
}
