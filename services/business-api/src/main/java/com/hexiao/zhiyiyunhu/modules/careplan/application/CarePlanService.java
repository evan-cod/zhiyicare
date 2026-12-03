package com.hexiao.zhiyiyunhu.modules.careplan.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.careplan.domain.CareItem;
import com.hexiao.zhiyiyunhu.modules.careplan.domain.CarePlan;
import com.hexiao.zhiyiyunhu.modules.careplan.domain.CarePlanItem;
import com.hexiao.zhiyiyunhu.modules.careplan.dto.CarePlanDtos.CareItemView;
import com.hexiao.zhiyiyunhu.modules.careplan.dto.CarePlanDtos.CarePlanView;
import com.hexiao.zhiyiyunhu.modules.careplan.dto.CarePlanDtos.CreateCareItemRequest;
import com.hexiao.zhiyiyunhu.modules.careplan.dto.CarePlanDtos.CreatePlanRequest;
import com.hexiao.zhiyiyunhu.modules.careplan.dto.CarePlanDtos.PlanItemInput;
import com.hexiao.zhiyiyunhu.modules.careplan.dto.CarePlanDtos.PlanItemView;
import com.hexiao.zhiyiyunhu.modules.careplan.dto.CarePlanDtos.UpdateDraftRequest;
import com.hexiao.zhiyiyunhu.modules.careplan.infrastructure.CareItemMapper;
import com.hexiao.zhiyiyunhu.modules.careplan.infrastructure.CarePlanItemMapper;
import com.hexiao.zhiyiyunhu.modules.careplan.infrastructure.CarePlanMapper;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.identity.api.IdentityApi;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.modules.resident.infrastructure.ResidentMapper;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CarePlanService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final DateTimeFormatter SLOT_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final CareItemMapper careItemMapper;
    private final CarePlanMapper planMapper;
    private final CarePlanItemMapper itemMapper;
    private final ResidentAccessApi accessApi;
    private final ResidentMapper residentMapper;
    private final IdentityApi identityApi;

    public CarePlanService(CareItemMapper careItemMapper, CarePlanMapper planMapper, CarePlanItemMapper itemMapper,
                           ResidentAccessApi accessApi, ResidentMapper residentMapper, IdentityApi identityApi) {
        this.careItemMapper = careItemMapper;
        this.planMapper = planMapper;
        this.itemMapper = itemMapper;
        this.accessApi = accessApi;
        this.residentMapper = residentMapper;
        this.identityApi = identityApi;
    }

    // ---------- 护理项目字典 ----------

    public List<CareItemView> listCareItems(boolean onlyEnabled) {
        return careItemMapper.selectList(Wrappers.<CareItem>lambdaQuery()
                        .eq(onlyEnabled, CareItem::getStatus, "ENABLED")
                        .orderByAsc(CareItem::getCode))
                .stream().map(i -> new CareItemView(i.getId(), i.getCode(), i.getName(), i.getDescription(), i.getStatus()))
                .toList();
    }

    @Transactional
    public Long createCareItem(CreateCareItemRequest req) {
        if (careItemMapper.selectCount(Wrappers.<CareItem>lambdaQuery().eq(CareItem::getCode, req.code())) > 0) {
            throw BusinessException.conflict("护理项目编码已存在");
        }
        CareItem item = new CareItem();
        item.setCode(req.code().trim());
        item.setName(req.name().trim());
        item.setDescription(req.description());
        item.setStatus("ENABLED");
        careItemMapper.insert(item);
        return item.getId();
    }

    @Transactional
    public void setCareItemStatus(Long id, String status) {
        CareItem item = careItemMapper.selectById(id);
        if (item == null) {
            throw BusinessException.notFound("护理项目不存在");
        }
        item.setStatus(status);
        careItemMapper.updateById(item);
    }

    // ---------- 护理计划 ----------

    public List<CarePlanView> listByResident(CurrentUserView actor, Long residentId) {
        requireAccess(actor, residentId);
        return planMapper.selectList(Wrappers.<CarePlan>lambdaQuery()
                        .eq(CarePlan::getResidentId, residentId)
                        .orderByDesc(CarePlan::getVersionNo))
                .stream().map(this::toView).toList();
    }

    public CarePlanView get(CurrentUserView actor, Long planId) {
        CarePlan plan = planMapper.selectById(planId);
        if (plan == null) {
            throw BusinessException.notFound("护理计划不存在");
        }
        requireAccess(actor, plan.getResidentId());
        return toView(plan);
    }

    /** 新建计划为草稿；同一老人允许多个草稿，但发布时只保留一个 ACTIVE 版本。 */
    @Transactional
    public Long createDraft(CurrentUserView actor, CreatePlanRequest req) {
        requireAccess(actor, req.residentId());
        Integer maxVersion = planMapper.selectList(Wrappers.<CarePlan>lambdaQuery()
                        .eq(CarePlan::getResidentId, req.residentId()))
                .stream().map(CarePlan::getVersionNo).filter(Objects::nonNull)
                .max(Integer::compareTo).orElse(0);
        CarePlan plan = new CarePlan();
        plan.setResidentId(req.residentId());
        plan.setVersionNo(maxVersion + 1);
        plan.setStatus(CarePlan.DRAFT);
        plan.setStartDate(req.startDate());
        plan.setEndDate(req.endDate());
        plan.setNote(req.note());
        plan.setCreatedBy(actor.id());
        planMapper.insert(plan);
        replaceItems(plan, req.items());
        return plan.getId();
    }

    @Transactional
    public void updateDraft(CurrentUserView actor, Long planId, UpdateDraftRequest req) {
        CarePlan plan = planMapper.selectById(planId);
        if (plan == null) {
            throw BusinessException.notFound("护理计划不存在");
        }
        requireAccess(actor, plan.getResidentId());
        if (!CarePlan.DRAFT.equals(plan.getStatus())) {
            throw BusinessException.rule("只有草稿可以修改；已发布计划请新建版本");
        }
        if (req.version() != null && !Objects.equals(req.version(), plan.getVersion())) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, "计划已被他人修改，请刷新后重试");
        }
        if (req.startDate() != null) plan.setStartDate(req.startDate());
        if (req.endDate() != null) plan.setEndDate(req.endDate());
        if (req.note() != null) plan.setNote(req.note());
        planMapper.updateById(plan);
        if (req.items() != null) {
            itemMapper.delete(Wrappers.<CarePlanItem>lambdaQuery().eq(CarePlanItem::getPlanId, planId));
            replaceItems(plan, req.items());
        }
    }

    /** 发布：同老人其它 ACTIVE 计划归档，本计划置为 ACTIVE。 */
    @Transactional
    public void publish(CurrentUserView actor, Long planId) {
        CarePlan plan = planMapper.selectById(planId);
        if (plan == null) {
            throw BusinessException.notFound("护理计划不存在");
        }
        requireAccess(actor, plan.getResidentId());
        if (!CarePlan.DRAFT.equals(plan.getStatus())) {
            throw BusinessException.rule("只有草稿可以发布");
        }
        List<CarePlanItem> items = itemMapper.selectList(Wrappers.<CarePlanItem>lambdaQuery()
                .eq(CarePlanItem::getPlanId, planId));
        if (items.isEmpty()) {
            throw BusinessException.rule("计划没有护理项目，不能发布");
        }
        planMapper.selectList(Wrappers.<CarePlan>lambdaQuery()
                        .eq(CarePlan::getResidentId, plan.getResidentId())
                        .eq(CarePlan::getStatus, CarePlan.ACTIVE))
                .forEach(active -> {
                    active.setStatus(CarePlan.ARCHIVED);
                    planMapper.updateById(active);
                });
        plan.setStatus(CarePlan.ACTIVE);
        planMapper.updateById(plan);
    }

    @Transactional
    public void archive(CurrentUserView actor, Long planId) {
        CarePlan plan = planMapper.selectById(planId);
        if (plan == null) {
            throw BusinessException.notFound("护理计划不存在");
        }
        requireAccess(actor, plan.getResidentId());
        if (CarePlan.ARCHIVED.equals(plan.getStatus())) {
            return;
        }
        plan.setStatus(CarePlan.ARCHIVED);
        planMapper.updateById(plan);
    }

    private void replaceItems(CarePlan plan, List<PlanItemInput> inputs) {
        for (PlanItemInput input : inputs) {
            if (careItemMapper.selectById(input.careItemId()) == null) {
                throw BusinessException.invalid("护理项目不存在");
            }
            CarePlanItem item = new CarePlanItem();
            item.setPlanId(plan.getId());
            item.setCareItemId(input.careItemId());
            item.setFrequency(input.frequency().trim());
            item.setTimeSlots(normalizeSlots(input.timeSlots()));
            item.setStartDate(input.startDate() == null ? plan.getStartDate() : input.startDate());
            item.setEndDate(input.endDate());
            item.setAssigneeId(input.assigneeId());
            item.setNote(input.note());
            itemMapper.insert(item);
        }
    }

    /** 时间段规范为 HH:mm,HH:mm，去空格去重并排序，供任务生成解析。 */
    static String normalizeSlots(String raw) {
        String[] parts = raw.split("[,，;；\\s]+");
        List<String> slots = java.util.Arrays.stream(parts)
                .map(String::trim).filter(s -> !s.isEmpty())
                .map(s -> {
                    // 仅校验格式不够：25:00 也匹配 d{2}:d{2}，必须真正解析一次
                    try {
                        return LocalTime.parse(s, SLOT_FORMAT);
                    } catch (java.time.format.DateTimeParseException e) {
                        throw BusinessException.invalid("执行时间格式应为 00:00–23:59：" + s);
                    }
                })
                .map(t -> t.format(SLOT_FORMAT))
                .distinct().sorted().toList();
        if (slots.isEmpty()) {
            throw BusinessException.invalid("至少填写一个执行时间");
        }
        return String.join(",", slots);
    }

    private void requireAccess(CurrentUserView actor, Long residentId) {
        if (!accessApi.canAccess(actor.id(), actor.isSupervisor(), residentId)) {
            throw BusinessException.notFound("老人档案不存在或无权访问");
        }
    }

    public CarePlanView toView(CarePlan plan) {
        var resident = residentMapper.selectById(plan.getResidentId());
        List<PlanItemView> items = itemMapper.selectList(Wrappers.<CarePlanItem>lambdaQuery()
                        .eq(CarePlanItem::getPlanId, plan.getId()))
                .stream().map(item -> {
                    CareItem careItem = careItemMapper.selectById(item.getCareItemId());
                    String assigneeName = item.getAssigneeId() == null ? null
                            : identityApi.findUser(item.getAssigneeId()).map(CurrentUserView::displayName).orElse(null);
                    return new PlanItemView(item.getId(), item.getCareItemId(),
                            careItem == null ? null : careItem.getName(), item.getFrequency(), item.getTimeSlots(),
                            item.getStartDate(), item.getEndDate(), item.getAssigneeId(), assigneeName, item.getNote());
                }).toList();
        return new CarePlanView(plan.getId(), plan.getResidentId(), resident == null ? null : resident.getName(),
                plan.getVersionNo(), plan.getStatus(), plan.getStartDate(), plan.getEndDate(), plan.getNote(),
                plan.getCreatedAt() == null ? null : plan.getCreatedAt().format(TS), plan.getVersion(), items);
    }

    public CarePlan requireActivePlan(Long planId) {
        CarePlan plan = planMapper.selectById(planId);
        if (plan == null) {
            throw BusinessException.notFound("护理计划不存在");
        }
        if (!CarePlan.ACTIVE.equals(plan.getStatus())) {
            throw BusinessException.rule("只有已发布的护理计划可以生成任务");
        }
        return plan;
    }

    public List<CarePlanItem> itemsOf(Long planId) {
        return itemMapper.selectList(Wrappers.<CarePlanItem>lambdaQuery().eq(CarePlanItem::getPlanId, planId));
    }

    public CareItem findCareItem(Long id) {
        return careItemMapper.selectById(id);
    }

    static LocalDate today() {
        return LocalDate.now();
    }
}
