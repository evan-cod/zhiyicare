package com.hexiao.zhiyiyunhu.modules.careplan.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.careplan.api.CarePlanApi;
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
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CarePlanService implements CarePlanApi {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final DateTimeFormatter SLOT_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final CareItemMapper careItemMapper;
    private final CarePlanMapper planMapper;
    private final CarePlanItemMapper itemMapper;
    private final ResidentAccessApi accessApi;
    private final IdentityApi identityApi;

    public CarePlanService(CareItemMapper careItemMapper, CarePlanMapper planMapper, CarePlanItemMapper itemMapper,
                           ResidentAccessApi accessApi, IdentityApi identityApi) {
        this.careItemMapper = careItemMapper;
        this.planMapper = planMapper;
        this.itemMapper = itemMapper;
        this.accessApi = accessApi;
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
        CareItem item = careItemMapper.lockById(id);
        if (item == null) {
            throw BusinessException.notFound("护理项目不存在");
        }
        if ("DISABLED".equals(status) && itemMapper.countActivePlanReferences(id) > 0) {
            throw BusinessException.rule("请先归档引用此项目的护理计划，再停用护理项目");
        }
        item.setStatus(status);
        if (careItemMapper.updateById(item) != 1) {
            throw BusinessException.conflict("护理项目状态已变化，请刷新后重试");
        }
    }

    // ---------- 护理计划 ----------

    public List<CarePlanView> listByResident(CurrentUserView actor, Long residentId) {
        requireAccess(actor, residentId);
        return toViews(actor, planMapper.selectList(Wrappers.<CarePlan>lambdaQuery()
                .eq(CarePlan::getResidentId, residentId)
                .orderByDesc(CarePlan::getVersionNo)));
    }

    public CarePlanView get(CurrentUserView actor, Long planId) {
        CarePlan plan = planMapper.selectById(planId);
        if (plan == null) {
            throw BusinessException.notFound("护理计划不存在");
        }
        requireAccess(actor, plan.getResidentId());
        return toViews(actor, List.of(plan)).get(0);
    }

    /** 新建计划为草稿；同一老人允许多个草稿，但发布时只保留一个 ACTIVE 版本。 */
    @Transactional
    public Long createDraft(CurrentUserView actor, CreatePlanRequest req) {
        requireAccess(actor, req.residentId());
        if (!accessApi.lockActiveResident(req.residentId())) {
            throw BusinessException.rule("已离开或归档的老人不能新建护理计划");
        }
        validatePlanDates(req.startDate(), req.endDate());
        CarePlan candidate = new CarePlan();
        candidate.setResidentId(req.residentId());
        candidate.setStartDate(req.startDate());
        candidate.setEndDate(req.endDate());
        validatePlanItems(candidate, req.items());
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
        CarePlan initial = planMapper.selectById(planId);
        if (initial == null) throw BusinessException.notFound("护理计划不存在");
        requireAccess(actor, initial.getResidentId());
        if (!accessApi.lockActiveResident(initial.getResidentId())) {
            throw BusinessException.rule("已离开或归档的老人不能修改护理计划");
        }
        CarePlan plan = planMapper.lockById(planId);
        if (plan == null) throw BusinessException.notFound("护理计划不存在");
        if (!Objects.equals(plan.getResidentId(), initial.getResidentId())) {
            throw BusinessException.conflict("护理计划关联已变化，请刷新后重试");
        }
        if (!CarePlan.DRAFT.equals(plan.getStatus())) {
            throw BusinessException.rule("只有草稿可以修改；已发布计划请新建版本");
        }
        if (req.version() == null) {
            throw BusinessException.invalid("修改护理计划必须提供 version");
        }
        if (!Objects.equals(req.version(), plan.getVersion())) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, "计划已被他人修改，请刷新后重试");
        }
        LocalDate start = req.startDate() == null ? plan.getStartDate() : req.startDate();
        LocalDate end = req.endDate() == null ? plan.getEndDate() : req.endDate();
        validatePlanDates(start, end);
        plan.setStartDate(start);
        plan.setEndDate(end);
        List<PlanItemInput> proposedItems = req.items() == null
                ? itemMapper.selectList(Wrappers.<CarePlanItem>lambdaQuery().eq(CarePlanItem::getPlanId, planId))
                    .stream().map(item -> new PlanItemInput(item.getCareItemId(), item.getFrequency(),
                            item.getTimeSlots(), item.getStartDate(), item.getEndDate(),
                            item.getAssigneeId(), item.getNote())).toList()
                : req.items();
        validatePlanItems(plan, proposedItems);
        if (req.note() != null) plan.setNote(req.note());
        if (planMapper.updateById(plan) != 1) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, "计划已被他人修改，请刷新后重试");
        }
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
        if (!accessApi.lockActiveResident(plan.getResidentId())) {
            throw BusinessException.rule("已离开或归档的老人不能发布护理计划");
        }
        plan = planMapper.lockById(planId);
        if (plan == null) throw BusinessException.notFound("护理计划不存在");
        if (!CarePlan.DRAFT.equals(plan.getStatus())) {
            throw BusinessException.rule("只有草稿可以发布");
        }
        List<CarePlanItem> items = itemMapper.selectList(Wrappers.<CarePlanItem>lambdaQuery()
                .eq(CarePlanItem::getPlanId, planId));
        if (items.isEmpty()) {
            throw BusinessException.rule("计划没有护理项目，不能发布");
        }
        validatePlanItems(plan, items.stream().map(item -> new PlanItemInput(item.getCareItemId(), item.getFrequency(),
                item.getTimeSlots(), item.getStartDate(), item.getEndDate(), item.getAssigneeId(), item.getNote())).toList());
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
        accessApi.lockResidentStatus(plan.getResidentId());
        plan = planMapper.lockById(planId);
        if (plan == null) throw BusinessException.notFound("护理计划不存在");
        if (CarePlan.ARCHIVED.equals(plan.getStatus())) {
            return;
        }
        plan.setStatus(CarePlan.ARCHIVED);
        planMapper.updateById(plan);
    }

    private void replaceItems(CarePlan plan, List<PlanItemInput> inputs) {
        for (PlanItemInput input : inputs) {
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

    private void validatePlanDates(LocalDate start, LocalDate end) {
        if (start == null) throw BusinessException.invalid("护理计划必须设置开始日期");
        if (end != null && end.isBefore(start)) throw BusinessException.invalid("护理计划结束日期不能早于开始日期");
    }

    private void validatePlanItems(CarePlan plan, List<PlanItemInput> inputs) {
        validatePlanDates(plan.getStartDate(), plan.getEndDate());
        Map<Long, CareItem> lockedItems = new java.util.LinkedHashMap<>();
        for (Long id : inputs.stream().map(PlanItemInput::careItemId).distinct().sorted().toList()) {
            CareItem item = careItemMapper.lockById(id);
            if (item == null || !"ENABLED".equals(item.getStatus())) {
                throw BusinessException.invalid("护理项目不存在或已停用");
            }
            lockedItems.put(id, item);
        }
        for (PlanItemInput input : inputs) {
            CareItem item = lockedItems.get(input.careItemId());
            if (item == null) throw BusinessException.invalid("护理项目不存在或已停用");
            LocalDate start = input.startDate() == null ? plan.getStartDate() : input.startDate();
            LocalDate end = input.endDate();
            if (end != null && end.isBefore(start)) throw BusinessException.invalid("护理项目结束日期不能早于开始日期");
            if (start.isBefore(plan.getStartDate()) || (plan.getEndDate() != null
                    && (start.isAfter(plan.getEndDate()) || (end != null && end.isAfter(plan.getEndDate()))))) {
                throw BusinessException.invalid("护理项目日期必须位于护理计划有效期内");
            }
            if (input.assigneeId() != null) {
                CurrentUserView assignee = identityApi.findUser(input.assigneeId())
                        .filter(user -> user.hasRole("CAREGIVER"))
                        .orElseThrow(() -> BusinessException.invalid("指定护理员不存在或已停用"));
                if (!accessApi.canAccess(assignee.id(), false, plan.getResidentId())) {
                    throw BusinessException.invalid("指定护理员尚未分配给该老人");
                }
            }
            normalizeSlots(input.timeSlots());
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

    private List<CarePlanView> toViews(CurrentUserView actor, List<CarePlan> plans) {
        if (plans.isEmpty()) return List.of();
        Map<Long, String> residentNames = accessApi.visibleNames(actor.id(), actor.isSupervisor(),
                plans.stream().map(CarePlan::getResidentId).distinct().toList());
        List<Long> planIds = plans.stream().map(CarePlan::getId).toList();
        Map<Long, List<CarePlanItem>> itemsByPlan = itemMapper.selectList(Wrappers.<CarePlanItem>lambdaQuery()
                        .in(CarePlanItem::getPlanId, planIds).orderByAsc(CarePlanItem::getId))
                .stream().collect(Collectors.groupingBy(CarePlanItem::getPlanId));
        List<Long> careItemIds = itemsByPlan.values().stream().flatMap(List::stream)
                .map(CarePlanItem::getCareItemId).distinct().sorted().toList();
        Map<Long, String> careNames = careItemIds.isEmpty() ? Map.of()
                : careItemMapper.selectList(Wrappers.<CareItem>lambdaQuery().in(CareItem::getId, careItemIds))
                        .stream().collect(Collectors.toMap(CareItem::getId, CareItem::getName));
        List<Long> assigneeIds = itemsByPlan.values().stream().flatMap(List::stream)
                .map(CarePlanItem::getAssigneeId).filter(Objects::nonNull).distinct().sorted().toList();
        Map<Long, String> assigneeNames = identityApi.activeDisplayNames(assigneeIds);
        return plans.stream().map(plan -> {
            List<PlanItemView> itemViews = itemsByPlan.getOrDefault(plan.getId(), List.of()).stream()
                    .map(item -> new PlanItemView(item.getId(), item.getCareItemId(), careNames.get(item.getCareItemId()),
                            item.getFrequency(), item.getTimeSlots(), item.getStartDate(), item.getEndDate(),
                            item.getAssigneeId(), item.getAssigneeId() == null ? null : assigneeNames.get(item.getAssigneeId()),
                            item.getNote())).toList();
            return new CarePlanView(plan.getId(), plan.getResidentId(), residentNames.get(plan.getResidentId()),
                    plan.getVersionNo(), plan.getStatus(), plan.getStartDate(), plan.getEndDate(), plan.getNote(),
                    plan.getCreatedAt() == null ? null : plan.getCreatedAt().format(TS), plan.getVersion(), itemViews);
        }).toList();
    }

    @Override
    public CarePlanApi.TaskPlan requireActivePlanForTasks(Long planId) {
        CarePlan plan = planMapper.selectById(planId);
        if (plan == null) throw BusinessException.notFound("护理计划不存在");
        if (!CarePlan.ACTIVE.equals(plan.getStatus())) {
            throw BusinessException.rule("只有已发布的护理计划可以生成任务");
        }
        return taskPlan(plan);
    }

    @Override
    public List<CarePlanApi.TaskPlanItem> taskItems(Long planId) {
        return itemMapper.selectList(Wrappers.<CarePlanItem>lambdaQuery().eq(CarePlanItem::getPlanId, planId))
                .stream().map(item -> new CarePlanApi.TaskPlanItem(item.getId(), item.getCareItemId(),
                        item.getStartDate(), item.getEndDate(), item.getTimeSlots(), item.getAssigneeId())).toList();
    }

    @Override
    public boolean lockAndValidatePlanForGeneration(Long planId, Long residentId) {
        CarePlan plan = planMapper.lockById(planId);
        if (plan == null || !residentId.equals(plan.getResidentId()) || !CarePlan.ACTIVE.equals(plan.getStatus())) {
            return false;
        }
        List<CarePlanItem> items = itemMapper.selectList(Wrappers.<CarePlanItem>lambdaQuery()
                .eq(CarePlanItem::getPlanId, planId));
        if (items.isEmpty()) throw BusinessException.rule("计划没有护理项目");
        for (Long careItemId : items.stream().map(CarePlanItem::getCareItemId).distinct().sorted().toList()) {
            CareItem careItem = careItemMapper.lockById(careItemId);
            if (careItem == null || !"ENABLED".equals(careItem.getStatus())) {
                throw BusinessException.rule("护理计划包含已停用项目，请归档并建立新版本");
            }
        }
        for (CarePlanItem planItem : items) {
            if (planItem.getAssigneeId() != null) {
                CurrentUserView assignee = identityApi.findUser(planItem.getAssigneeId())
                        .filter(user -> user.hasRole("CAREGIVER"))
                        .orElseThrow(() -> BusinessException.rule("计划指定的护理员不存在或已停用"));
                if (!accessApi.canAccess(assignee.id(), false, residentId)) {
                    throw BusinessException.rule("计划指定护理员已不再分配给该老人");
                }
            }
        }
        return true;
    }

    @Override
    public boolean hasActivePlan(Long residentId) {
        return planMapper.selectCount(Wrappers.<CarePlan>lambdaQuery().eq(CarePlan::getResidentId, residentId)
                .eq(CarePlan::getStatus, CarePlan.ACTIVE)) > 0;
    }

    private CarePlanApi.TaskPlan taskPlan(CarePlan plan) {
        return new CarePlanApi.TaskPlan(plan.getId(), plan.getResidentId(), plan.getStartDate(), plan.getEndDate());
    }

    @Override
    public Map<Long, String> itemNames(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return careItemMapper.selectList(Wrappers.<CareItem>lambdaQuery()
                        .select(CareItem::getId, CareItem::getName).in(CareItem::getId, ids))
                .stream().collect(Collectors.toMap(CareItem::getId, CareItem::getName));
    }

}
