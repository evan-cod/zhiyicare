package com.hexiao.zhiyiyunhu.modules.caretask.application;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hexiao.zhiyiyunhu.modules.careplan.application.CarePlanService;
import com.hexiao.zhiyiyunhu.modules.careplan.domain.CareItem;
import com.hexiao.zhiyiyunhu.modules.careplan.domain.CarePlan;
import com.hexiao.zhiyiyunhu.modules.careplan.domain.CarePlanItem;
import com.hexiao.zhiyiyunhu.modules.caretask.domain.CareTask;
import com.hexiao.zhiyiyunhu.modules.caretask.domain.CareTaskRecord;
import com.hexiao.zhiyiyunhu.modules.caretask.dto.CareTaskDtos.BatchCreateResponse;
import com.hexiao.zhiyiyunhu.modules.caretask.dto.CareTaskDtos.CorrectionRequest;
import com.hexiao.zhiyiyunhu.modules.caretask.dto.CareTaskDtos.RecordView;
import com.hexiao.zhiyiyunhu.modules.caretask.dto.CareTaskDtos.ResidentBatchResult;
import com.hexiao.zhiyiyunhu.modules.caretask.dto.CareTaskDtos.TaskDetailView;
import com.hexiao.zhiyiyunhu.modules.caretask.dto.CareTaskDtos.TaskView;
import com.hexiao.zhiyiyunhu.modules.caretask.infrastructure.CareTaskMapper;
import com.hexiao.zhiyiyunhu.modules.caretask.infrastructure.CareTaskRecordMapper;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.identity.api.IdentityApi;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.modules.resident.infrastructure.ResidentMapper;
import com.hexiao.zhiyiyunhu.platform.redis.ResidentTaskLock;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import com.hexiao.zhiyiyunhu.shared.PageResult;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import com.hexiao.zhiyiyunhu.platform.redis.CacheInvalidationEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 护理任务生成与执行。
 *
 * 批量生成的并发语义：
 * 1. 按 residentId 升序逐老人处理，避免不同请求之间锁顺序交叉。
 * 2. 每位老人：Redis 锁 → 本地事务 → 重新校验 → 插入任务（dedup_key 唯一）→ 提交 → 释放锁。
 * 3. 锁超时返回冲突而不是无限等待；即使锁失效，唯一约束仍保证不重复建任务。
 * 4. 多老人批次允许部分成功，逐老人返回结果。
 */
@Service
public class CareTaskService {

    private static final Logger log = LoggerFactory.getLogger(CareTaskService.class);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter SLOT = DateTimeFormatter.ofPattern("HH:mm");
    private static final Duration LOCK_WAIT = Duration.ofSeconds(3);

    private final CareTaskMapper taskMapper;
    private final CareTaskRecordMapper recordMapper;
    private final CarePlanService carePlanService;
    private final ResidentAccessApi accessApi;
    private final ResidentMapper residentMapper;
    private final IdentityApi identityApi;
    private final ResidentTaskLock taskLock;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public CareTaskService(CareTaskMapper taskMapper, CareTaskRecordMapper recordMapper,
                           CarePlanService carePlanService, ResidentAccessApi accessApi,
                           ResidentMapper residentMapper, IdentityApi identityApi,
                           ResidentTaskLock taskLock, PlatformTransactionManager txManager, Clock clock,
                           ApplicationEventPublisher events) {
        this.taskMapper = taskMapper;
        this.recordMapper = recordMapper;
        this.carePlanService = carePlanService;
        this.accessApi = accessApi;
        this.residentMapper = residentMapper;
        this.identityApi = identityApi;
        this.taskLock = taskLock;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
        this.events = events;
    }

    /** 由计划生成 [fromDate, toDate] 区间的任务，返回逐老人结果。 */
    public BatchCreateResponse generate(CurrentUserView actor, Long planId, LocalDate fromDate, LocalDate toDate) {
        if (fromDate.isAfter(toDate)) {
            throw BusinessException.invalid("开始日期不能晚于结束日期");
        }
        if (fromDate.plusDays(62).isBefore(toDate)) {
            throw BusinessException.invalid("单次生成不超过 62 天");
        }
        CarePlan plan = carePlanService.requireActivePlan(planId);
        if (!accessApi.canAccess(actor.id(), actor.isSupervisor(), plan.getResidentId())) {
            throw BusinessException.forbidden("无权为该老人生成任务");
        }
        List<CarePlanItem> items = carePlanService.itemsOf(planId);
        if (items.isEmpty()) {
            throw BusinessException.rule("计划没有护理项目");
        }

        // 按老人分组：本接口一次只针对一个计划，但保留按老人串行化结构以支持未来扩展
        Map<Long, List<CarePlanItem>> byResident = new LinkedHashMap<>();
        byResident.put(plan.getResidentId(), items);

        List<ResidentBatchResult> results = new ArrayList<>();
        int created = 0, existing = 0, failed = 0;
        for (Map.Entry<Long, List<CarePlanItem>> entry : byResident.entrySet()) {
            Long residentId = entry.getKey();
            ResidentBatchResult r = generateForResident(actor, plan, entry.getValue(), residentId, fromDate, toDate);
            results.add(r);
            created += r.created();
            existing += r.existing();
            failed += r.failed();
        }
        if (created > 0) {
            events.publishEvent(new CacheInvalidationEvent(this));
        }
        return new BatchCreateResponse(byResident.size(), created, existing, failed, results);
    }

    private ResidentBatchResult generateForResident(CurrentUserView actor, CarePlan plan, List<CarePlanItem> items,
                                                    Long residentId, LocalDate fromDate, LocalDate toDate) {
        String residentName = residentMapper.selectById(residentId) == null ? null
                : residentMapper.selectById(residentId).getName();
        String token = taskLock.tryAcquire(residentId, LOCK_WAIT);
        if (token == null) {
            return new ResidentBatchResult(residentId, residentName, "FAILED", 0, 0, 1,
                    ErrorCode.TASK_CREATE_BUSY.name(), "该老人任务正在由其他请求生成，请稍后重试");
        }
        int created = 0, existing = 0;
        try {
            // 逐天构造任务数据，然后在单个本地事务中插入
            List<CareTask> planned = new ArrayList<>();
            for (LocalDate day = fromDate; !day.isAfter(toDate); day = day.plusDays(1)) {
                for (CarePlanItem item : items) {
                    if (item.getStartDate() != null && day.isBefore(item.getStartDate())) continue;
                    if (item.getEndDate() != null && day.isAfter(item.getEndDate())) continue;
                    if (plan.getEndDate() != null && day.isAfter(plan.getEndDate())) continue;
                    for (String slot : item.getTimeSlots().split(",")) {
                        LocalDateTime start = LocalDateTime.of(day, LocalTime.parse(slot.trim(), SLOT));
                        CareTask task = new CareTask();
                        task.setResidentId(residentId);
                        task.setCareItemId(item.getCareItemId());
                        task.setPlanId(plan.getId());
                        task.setPlanItemId(item.getId());
                        task.setWindowStart(start);
                        task.setWindowEnd(start.plusHours(1));
                        task.setAssigneeId(item.getAssigneeId());
                        task.setStatus(CareTask.PENDING);
                        task.setDedupKey(dedupKey(residentId, item.getCareItemId(), start, start.plusHours(1)));
                        task.setCreatedBy(actor.id());
                        planned.add(task);
                    }
                }
            }
            // 事务内重新校验并插入；唯一冲突读取已有记录并计为 existing
            Object[] counts = tx.execute(status -> {
                int c = 0, e = 0;
                for (CareTask task : planned) {
                    CareTask duplicate = taskMapper.selectOne(Wrappers.<CareTask>lambdaQuery()
                            .eq(CareTask::getDedupKey, task.getDedupKey()).last("LIMIT 1"));
                    if (duplicate != null) {
                        e++;
                        continue;
                    }
                    try {
                        taskMapper.insert(task);
                        c++;
                    } catch (DuplicateKeyException ex) {
                        e++;
                    }
                }
                return new Object[]{c, e};
            });
            created = (int) counts[0];
            existing = (int) counts[1];
            return new ResidentBatchResult(residentId, residentName, "OK", created, existing, 0, null, null);
        } catch (Exception ex) {
            log.warn("生成护理任务失败 residentId={}", residentId, ex);
            return new ResidentBatchResult(residentId, residentName, "FAILED", created, existing, 1,
                    ErrorCode.INTERNAL_ERROR.name(), "生成失败，请重试");
        } finally {
            taskLock.release(residentId, token);
        }
    }

    /** dedup_key = SHA-256(residentId|careItemId|windowStart|windowEnd)，与 planId 无关。 */
    static String dedupKey(Long residentId, Long careItemId, LocalDateTime start, LocalDateTime end) {
        String raw = residentId + "|" + careItemId + "|" + start + "|" + end;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------- 查询 ----------

    public PageResult<TaskView> list(CurrentUserView actor, String status, LocalDate date, Long residentId,
                                     Long assigneeId, long page, long size) {
        LambdaQueryWrapper<CareTask> query = Wrappers.<CareTask>lambdaQuery()
                .eq(status != null && !status.isBlank(), CareTask::getStatus, status)
                .ge(date != null, CareTask::getWindowStart, date == null ? null : date.atStartOfDay())
                .lt(date != null, CareTask::getWindowStart, date == null ? null : date.plusDays(1).atStartOfDay())
                .eq(residentId != null, CareTask::getResidentId, residentId)
                .eq(assigneeId != null, CareTask::getAssigneeId, assigneeId)
                .orderByAsc(CareTask::getWindowStart).orderByAsc(CareTask::getId);
        if (!actor.isSupervisor()) {
            // 护理员只能看到本人任务
            query.eq(CareTask::getAssigneeId, actor.id());
        }
        Page<CareTask> result = taskMapper.selectPage(new Page<>(page, size), query);
        return PageResult.of(result.getRecords().stream().map(this::toView).toList(), page, size, result.getTotal());
    }

    public TaskDetailView detail(CurrentUserView actor, Long taskId) {
        CareTask task = requireVisible(actor, taskId);
        List<RecordView> records = recordMapper.selectList(Wrappers.<CareTaskRecord>lambdaQuery()
                        .eq(CareTaskRecord::getTaskId, taskId).orderByAsc(CareTaskRecord::getId))
                .stream().map(r -> new RecordView(r.getId(), r.getAction(),
                        identityApi.findUser(r.getOperatorId()).map(CurrentUserView::displayName).orElse("已删除账号"),
                        r.getResult(), r.getNote(), r.getOccurredAt() == null ? null : r.getOccurredAt().format(TS)))
                .toList();
        return new TaskDetailView(toView(task), records);
    }

    // ---------- 状态流转 ----------

    public TaskView start(CurrentUserView actor, Long taskId) {
        CareTask task = requireExecutable(actor, taskId);
        if (!CareTask.PENDING.equals(task.getStatus())) {
            throw BusinessException.rule("只有待执行任务可以开始");
        }
        transition(task, CareTask.IN_PROGRESS, "START", null, null, actor);
        return toView(task);
    }

    public TaskView complete(CurrentUserView actor, Long taskId, String result, String note) {
        CareTask task = requireExecutable(actor, taskId);
        if (!CareTask.IN_PROGRESS.equals(task.getStatus()) && !CareTask.PENDING.equals(task.getStatus())) {
            throw BusinessException.rule("只有待执行或执行中的任务可以完成");
        }
        transition(task, CareTask.COMPLETED, "COMPLETE", result, note, actor);
        return toView(task);
    }

    /** COMPLETED 任务不重开，错误结果通过追加更正记录处理。 */
    public TaskView cancel(CurrentUserView actor, Long taskId, String reason) {
        CareTask task = requireVisible(actor, taskId);
        if (!CareTask.PENDING.equals(task.getStatus()) && !CareTask.IN_PROGRESS.equals(task.getStatus())) {
            throw BusinessException.rule("只有待执行或执行中的任务可以取消");
        }
        transition(task, CareTask.CANCELLED, "CANCEL", null, reason, actor);
        return toView(task);
    }

    public TaskView reopen(CurrentUserView actor, Long taskId) {
        CareTask task = requireVisible(actor, taskId);
        if (!CareTask.CANCELLED.equals(task.getStatus())) {
            throw BusinessException.rule("只有已取消任务可以重开");
        }
        transition(task, CareTask.PENDING, "REOPEN", null, null, actor);
        return toView(task);
    }

    public TaskView reassign(CurrentUserView actor, Long taskId, Long assigneeId) {
        CareTask task = requireVisible(actor, taskId);
        CurrentUserView assignee = identityApi.findUser(assigneeId)
                .filter(u -> u.hasRole("CAREGIVER"))
                .orElseThrow(() -> BusinessException.invalid("指定的护理员不存在或未启用"));
        if (CareTask.COMPLETED.equals(task.getStatus())) {
            throw BusinessException.rule("已完成任务不能改派");
        }
        task.setAssigneeId(assignee.id());
        taskMapper.updateById(task);
        return toView(task);
    }

    public void correction(CurrentUserView actor, Long taskId, CorrectionRequest req) {
        CareTask task = requireVisible(actor, taskId);
        if (!CareTask.COMPLETED.equals(task.getStatus())) {
            throw BusinessException.rule("只有已完成任务可以记录更正");
        }
        appendRecord(taskId, "CORRECTION", req.result(), req.note(), actor);
    }

    private void transition(CareTask task, String newStatus, String action, String result, String note,
                            CurrentUserView actor) {
        String expected = task.getStatus();
        task.setStatus(newStatus);
        int updated = taskMapper.updateById(task);
        if (updated == 0) {
            // 乐观锁失败：并发状态迁移，按冲突返回
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, "任务状态已被其他操作更新，请刷新");
        }
        appendRecord(task.getId(), action, result, note, actor);
        events.publishEvent(new CacheInvalidationEvent(this));
        log.debug("护理任务状态 {} -> {} taskId={} actor={}", expected, newStatus, task.getId(), actor.username());
    }

    private void appendRecord(Long taskId, String action, String result, String note, CurrentUserView actor) {
        CareTaskRecord record = new CareTaskRecord();
        record.setTaskId(taskId);
        record.setAction(action);
        record.setOperatorId(actor.id());
        record.setResult(result);
        record.setNote(note);
        record.setOccurredAt(LocalDateTime.now(clock));
        recordMapper.insert(record);
    }

    private CareTask requireVisible(CurrentUserView actor, Long taskId) {
        CareTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw BusinessException.notFound("任务不存在");
        }
        boolean supervisor = actor.isSupervisor();
        if (!supervisor && !actor.id().equals(task.getAssigneeId())) {
            throw BusinessException.notFound("任务不存在或无权访问");
        }
        if (supervisor && !accessApi.canAccess(actor.id(), true, task.getResidentId())) {
            throw BusinessException.forbidden("无权访问该老人的任务");
        }
        return task;
    }

    private CareTask requireExecutable(CurrentUserView actor, Long taskId) {
        CareTask task = taskMapper.selectById(taskId);
        if (task == null || !actor.id().equals(task.getAssigneeId())) {
            throw BusinessException.forbidden("只有任务责任人可以执行");
        }
        return task;
    }

    public TaskView toView(CareTask task) {
        CareItem item = carePlanService.findCareItem(task.getCareItemId());
        var resident = residentMapper.selectById(task.getResidentId());
        return new TaskView(task.getId(), task.getResidentId(), resident == null ? null : resident.getName(),
                task.getCareItemId(), item == null ? null : item.getName(), task.getPlanId(),
                task.getWindowStart() == null ? null : task.getWindowStart().format(TS),
                task.getWindowEnd() == null ? null : task.getWindowEnd().format(TS),
                task.getAssigneeId(),
                task.getAssigneeId() == null ? null
                        : identityApi.findUser(task.getAssigneeId()).map(CurrentUserView::displayName).orElse(null),
                task.getStatus(), task.getVersion());
    }
}
