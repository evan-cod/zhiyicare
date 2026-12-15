package com.hexiao.zhiyiyunhu.modules.resident.application;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hexiao.zhiyiyunhu.modules.audit.api.AuditApi;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.identity.api.IdentityApi;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.modules.resident.domain.Resident;
import com.hexiao.zhiyiyunhu.modules.resident.domain.ResidentAssignment;
import com.hexiao.zhiyiyunhu.modules.resident.dto.ResidentDtos.AssignmentView;
import com.hexiao.zhiyiyunhu.modules.resident.dto.ResidentDtos.CreateResidentRequest;
import com.hexiao.zhiyiyunhu.modules.resident.dto.ResidentDtos.ResidentResponse;
import com.hexiao.zhiyiyunhu.modules.resident.dto.ResidentDtos.UpdateResidentRequest;
import com.hexiao.zhiyiyunhu.modules.resident.infrastructure.ResidentAssignmentMapper;
import com.hexiao.zhiyiyunhu.modules.resident.infrastructure.ResidentMapper;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.PageResult;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import com.hexiao.zhiyiyunhu.platform.redis.CacheInvalidationEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ResidentService {

    private static final ZoneId INSTITUTION_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final ResidentMapper residentMapper;
    private final ResidentAssignmentMapper assignmentMapper;
    private final ResidentAccessApi accessApi;
    private final IdentityApi identityApi;
    private final ApplicationEventPublisher events;
    private final AuditApi auditApi;
    private final Clock clock;

    public ResidentService(ResidentMapper residentMapper, ResidentAssignmentMapper assignmentMapper,
                           ResidentAccessApi accessApi, IdentityApi identityApi,
                           ApplicationEventPublisher events, AuditApi auditApi, Clock clock) {
        this.residentMapper = residentMapper;
        this.assignmentMapper = assignmentMapper;
        this.accessApi = accessApi;
        this.identityApi = identityApi;
        this.events = events;
        this.auditApi = auditApi;
        this.clock = clock;
    }

    public PageResult<ResidentResponse> list(CurrentUserView actor, String keyword, String status, long page, long size) {
        List<Long> scope = accessApi.scopedResidentIds(actor.id(), actor.isSupervisor());
        LambdaQueryWrapper<Resident> query = Wrappers.<Resident>lambdaQuery()
                .eq(status != null && !status.isBlank(), Resident::getStatus, status)
                .and(keyword != null && !keyword.isBlank(), w -> w
                        .like(Resident::getName, keyword).or().like(Resident::getResidentNo, keyword))
                .orderByDesc(Resident::getId);
        if (scope != null) {
            if (scope.isEmpty()) {
                return PageResult.of(List.of(), page, size, 0);
            }
            query.in(Resident::getId, scope);
        }
        Page<Resident> result = residentMapper.selectPage(new Page<>(page, size), query);
        return PageResult.of(result.getRecords().stream().map(this::toResponse).toList(),
                page, size, result.getTotal());
    }

    public ResidentResponse get(CurrentUserView actor, Long id) {
        Resident resident = requireAccessible(actor, id);
        return toResponse(resident);
    }

    @Transactional
    public ResidentResponse create(CurrentUserView actor, CreateResidentRequest req) {
        Resident resident = new Resident();
        resident.setName(req.name().trim());
        resident.setGender(req.gender());
        resident.setBirthDate(req.birthDate());
        resident.setIdCardEnc(maskToStorage(req.idCard()));
        resident.setPhone(req.phone());
        resident.setContactName(req.contactName());
        resident.setContactPhone(req.contactPhone());
        resident.setContactRelation(req.contactRelation());
        resident.setCareLevel(req.careLevel());
        resident.setHealthNotes(req.healthNotes());
        resident.setAllergyNotes(req.allergyNotes());
        resident.setStatus(Resident.STATUS_ACTIVE);
        resident.setResidentNo(nextResidentNo());
        residentMapper.insert(resident);
        auditApi.success(actor, AuditApi.Action.RESIDENT_CREATE, AuditApi.ObjectType.RESIDENT,
                resident.getId(), resident.getId(),
                new AuditApi.Metadata(null, resident.getVersion(), null, resident.getStatus()));
        return toResponse(resident);
    }

    @Transactional
    public ResidentResponse update(CurrentUserView actor, Long id, UpdateResidentRequest req) {
        Resident resident = requireAccessible(actor, id);
        if (req.version() != null && !Objects.equals(req.version(), resident.getVersion())) {
            throw new BusinessException(com.hexiao.zhiyiyunhu.shared.ErrorCode.VERSION_CONFLICT,
                    "档案已被他人修改，请刷新后重试");
        }
        Integer fromVersion = resident.getVersion();
        String fromStatus = resident.getStatus();
        if (req.name() != null && !req.name().isBlank()) resident.setName(req.name().trim());
        if (req.gender() != null) resident.setGender(req.gender());
        if (req.birthDate() != null) resident.setBirthDate(req.birthDate());
        if (req.idCard() != null) resident.setIdCardEnc(maskToStorage(req.idCard()));
        if (req.phone() != null) resident.setPhone(req.phone());
        if (req.contactName() != null) resident.setContactName(req.contactName());
        if (req.contactPhone() != null) resident.setContactPhone(req.contactPhone());
        if (req.contactRelation() != null) resident.setContactRelation(req.contactRelation());
        if (req.careLevel() != null) resident.setCareLevel(req.careLevel());
        if (req.healthNotes() != null) resident.setHealthNotes(req.healthNotes());
        if (req.allergyNotes() != null) resident.setAllergyNotes(req.allergyNotes());
        if (residentMapper.updateById(resident) == 0) {
            throw new BusinessException(com.hexiao.zhiyiyunhu.shared.ErrorCode.VERSION_CONFLICT,
                    "档案已被他人修改，请刷新后重试");
        }
        auditApi.success(actor, AuditApi.Action.RESIDENT_UPDATE, AuditApi.ObjectType.RESIDENT,
                resident.getId(), resident.getId(),
                new AuditApi.Metadata(fromVersion, resident.getVersion(), fromStatus, resident.getStatus()));
        return toResponse(resident);
    }

    @Transactional
    public void assign(CurrentUserView actor, Long residentId, Long caregiverId, LocalDate startDate) {
        requireAccessible(actor, residentId);
        if (!accessApi.lockActiveResident(residentId)) {
            throw BusinessException.rule("已离开或归档的老人不能新增护理员分配");
        }
        CurrentUserView caregiver = identityApi.findUser(caregiverId)
                .filter(u -> u.hasRole("CAREGIVER"))
                .orElseThrow(() -> BusinessException.invalid("指定的护理员不存在或未启用"));
        if (assignmentMapper.countActiveStatus(residentId, caregiverId) > 0) {
            throw BusinessException.conflict("该护理员已分配给此老人");
        }
        ResidentAssignment assignment = new ResidentAssignment();
        assignment.setResidentId(residentId);
        assignment.setCaregiverId(caregiver.id());
        assignment.setStartDate(startDate == null ? LocalDate.now(clock.withZone(INSTITUTION_ZONE)) : startDate);
        assignment.setStatus(ResidentAssignment.STATUS_ACTIVE);
        assignment.setCreatedBy(actor.id());
        assignmentMapper.insert(assignment);
        events.publishEvent(new CacheInvalidationEvent(this));
    }

    @Transactional
    public void unassign(CurrentUserView actor, Long residentId, Long caregiverId) {
        requireAccessible(actor, residentId);
        if (!accessApi.lockActiveResident(residentId)) {
            throw BusinessException.rule("已离开或归档的老人不能修改护理员分配");
        }
        ResidentAssignment active = assignmentMapper.selectOne(Wrappers.<ResidentAssignment>lambdaQuery()
                .eq(ResidentAssignment::getResidentId, residentId)
                .eq(ResidentAssignment::getCaregiverId, caregiverId)
                .eq(ResidentAssignment::getStatus, ResidentAssignment.STATUS_ACTIVE)
                .le(ResidentAssignment::getStartDate, LocalDate.now(clock.withZone(INSTITUTION_ZONE)))
                .and(w -> w.isNull(ResidentAssignment::getEndDate)
                        .or().ge(ResidentAssignment::getEndDate, LocalDate.now(clock.withZone(INSTITUTION_ZONE))))
                .last("LIMIT 1"));
        if (active == null) {
            throw BusinessException.notFound("未找到生效中的分配");
        }
        active.setStatus(ResidentAssignment.STATUS_ENDED);
        active.setEndDate(LocalDate.now(clock.withZone(INSTITUTION_ZONE)));
        assignmentMapper.updateById(active);
        events.publishEvent(new CacheInvalidationEvent(this));
    }

    public Resident requireAccessible(CurrentUserView actor, Long id) {
        Resident resident = residentMapper.selectById(id);
        if (resident == null || !accessApi.canAccess(actor.id(), actor.isSupervisor(), id)) {
            // 无权与不存在返回同一种错误，避免探测档案是否存在
            throw BusinessException.notFound("老人档案不存在或无权访问");
        }
        return resident;
    }

    private ResidentResponse toResponse(Resident r) {
        List<AssignmentView> caregivers = assignmentMapper
                .selectList(Wrappers.<ResidentAssignment>lambdaQuery()
                        .eq(ResidentAssignment::getResidentId, r.getId())
                        .eq(ResidentAssignment::getStatus, ResidentAssignment.STATUS_ACTIVE))
                .stream()
                .map(a -> new AssignmentView(a.getCaregiverId(),
                        identityApi.findUser(a.getCaregiverId()).map(CurrentUserView::displayName).orElse("已删除账号"),
                        a.getStartDate()))
                .toList();
        return new ResidentResponse(r.getId(), r.getResidentNo(), r.getName(), r.getGender(), r.getBirthDate(),
                maskIdCard(r.getIdCardEnc()), r.getPhone(), r.getContactName(), r.getContactPhone(),
                r.getContactRelation(), r.getCareLevel(), r.getHealthNotes(), r.getAllergyNotes(),
                r.getStatus(), r.getVersion(),
                r.getCreatedAt() == null ? null : r.getCreatedAt().format(TS), null, caregivers);
    }

    /** 演示阶段仅做展示级脱敏；生产应使用不可逆加密或字段级密钥管理。 */
    private String maskToStorage(String idCard) {
        if (idCard == null || idCard.isBlank()) {
            return null;
        }
        return idCard.trim();
    }

    private String maskIdCard(String value) {
        if (value == null || value.length() < 8) {
            return null;
        }
        return value.substring(0, 4) + "**********" + value.substring(value.length() - 4);
    }

    private String nextResidentNo() {
        Long max = residentMapper.selectCount(Wrappers.<Resident>lambdaQuery());
        long seq = (max == null ? 0 : max) + 1;
        String candidate = "ZY" + LocalDate.now(clock.withZone(INSTITUTION_ZONE)).format(DateTimeFormatter.BASIC_ISO_DATE) + String.format("%04d", seq);
        // 并发创建时若撞号则顺延，最多尝试 20 次
        for (int i = 0; i < 20; i++) {
            String no = i == 0 ? candidate : candidate + "-" + i;
            if (residentMapper.selectCount(Wrappers.<Resident>lambdaQuery().eq(Resident::getResidentNo, no)) == 0) {
                return no;
            }
        }
        throw BusinessException.conflict("生成档案号冲突，请重试");
    }
}
