package com.hexiao.zhiyiyunhu.modules.admission.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.admission.domain.ActiveResidency;
import com.hexiao.zhiyiyunhu.modules.audit.api.AuditApi;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.careplan.api.CarePlanApi;
import com.hexiao.zhiyiyunhu.modules.caretask.api.CareTaskApi;
import com.hexiao.zhiyiyunhu.modules.admission.domain.AdmissionRecord;
import com.hexiao.zhiyiyunhu.modules.admission.domain.BedTransferRecord;
import com.hexiao.zhiyiyunhu.modules.admission.dto.AdmissionDtos.AdmissionView;
import com.hexiao.zhiyiyunhu.modules.admission.dto.AdmissionDtos.BedOption;
import com.hexiao.zhiyiyunhu.modules.admission.dto.AdmissionDtos.BedOptions;
import com.hexiao.zhiyiyunhu.modules.admission.infrastructure.ActiveResidencyMapper;
import com.hexiao.zhiyiyunhu.modules.admission.infrastructure.AdmissionRecordMapper;
import com.hexiao.zhiyiyunhu.modules.admission.infrastructure.BedTransferRecordMapper;
import com.hexiao.zhiyiyunhu.modules.facility.api.FacilityApi;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import com.hexiao.zhiyiyunhu.platform.redis.CacheInvalidationEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdmissionService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final AdmissionRecordMapper admissionMapper;
    private final ActiveResidencyMapper residencyMapper;
    private final BedTransferRecordMapper transferMapper;
    private final FacilityApi facilityApi;
    private final ResidentAccessApi residentAccessApi;
    private final CarePlanApi carePlanApi;
    private final CareTaskApi careTaskApi;
    private final AuditApi auditApi;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public AdmissionService(AdmissionRecordMapper admissionMapper, ActiveResidencyMapper residencyMapper,
                            BedTransferRecordMapper transferMapper,
                            FacilityApi facilityApi,
                            ResidentAccessApi residentAccessApi, CarePlanApi carePlanApi, CareTaskApi careTaskApi, AuditApi auditApi,
                            Clock clock, ApplicationEventPublisher events) {
        this.admissionMapper = admissionMapper;
        this.residencyMapper = residencyMapper;
        this.transferMapper = transferMapper;
        this.facilityApi = facilityApi;
        this.residentAccessApi = residentAccessApi;
        this.carePlanApi = carePlanApi;
        this.careTaskApi = careTaskApi;
        this.auditApi = auditApi;
        this.clock = clock;
        this.events = events;
    }

    /**
     * 入住：同一事务内写入住记录与当前在住关系。
     * active_residency 上 resident_id 与 bed_id 均有唯一约束，并发占床由数据库兜底。
     */
    @Transactional
    public Long admit(Long actorId, Long residentId, Long bedId, String note) {
        String residentStatus = residentAccessApi.lockResidentStatus(residentId);
        if (residentStatus == null) throw BusinessException.notFound("老人档案不存在");
        if ("ARCHIVED".equals(residentStatus)) throw BusinessException.rule("已归档老人不能重新办理入住");
        if (!"ACTIVE".equals(residentStatus) && !"LEFT".equals(residentStatus)) {
            throw BusinessException.rule("老人档案当前状态不允许入住");
        }
        facilityApi.findEnabledBed(bedId).orElseThrow(() -> BusinessException.rule("床位不存在或已停用"));
        if (residencyMapper.selectOne(Wrappers.<ActiveResidency>lambdaQuery()
                .eq(ActiveResidency::getResidentId, residentId).last("LIMIT 1")) != null) {
            throw BusinessException.conflict("该老人已在住，请先办理退住或转床");
        }
        if (residencyMapper.selectOne(Wrappers.<ActiveResidency>lambdaQuery()
                .eq(ActiveResidency::getBedId, bedId).last("LIMIT 1")) != null) {
            throw new BusinessException(ErrorCode.BED_OCCUPIED, "该床位已被占用");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        AdmissionRecord record = new AdmissionRecord();
        record.setResidentId(residentId);
        record.setAdmitAt(now);
        record.setStatus(AdmissionRecord.STATUS_ACTIVE);
        record.setNote(note);
        record.setOperatedBy(actorId);
        admissionMapper.insert(record);

        ActiveResidency residency = new ActiveResidency();
        residency.setResidentId(residentId);
        residency.setBedId(bedId);
        residency.setAdmissionId(record.getId());
        residency.setSince(now);
        try {
            residencyMapper.insert(residency);
        } catch (DuplicateKeyException ex) {
            // 并发下单成功：唯一约束阻止双占床/双入住，转成业务冲突
            throw new BusinessException(ErrorCode.BED_OCCUPIED, "床位或入住关系已被并发占用，请刷新");
        }
        if ("LEFT".equals(residentStatus)
                && !residentAccessApi.transitionResidentStatus(residentId, "LEFT", "ACTIVE")) {
            throw BusinessException.conflict("老人档案状态更新冲突，请刷新后重试");
        }
        events.publishEvent(new CacheInvalidationEvent(this));
        return record.getId();
    }

    /** 转床：锁定当前入住关系后更新床位，并追加转床历史。 */
    @Transactional
    public void transfer(Long actorId, Long admissionId, Long toBedId, String reason) {
        AdmissionRecord record = admissionMapper.lockById(admissionId);
        if (record == null || !AdmissionRecord.STATUS_ACTIVE.equals(record.getStatus())) {
            throw BusinessException.notFound("在住记录不存在或已退住");
        }
        ActiveResidency residency = residencyMapper.lockByAdmissionId(admissionId);
        if (residency == null) {
            throw BusinessException.rule("当前入住关系异常，请刷新");
        }
        if (residency.getBedId().equals(toBedId)) {
            throw BusinessException.rule("新床位与原床位相同");
        }
        facilityApi.findEnabledBed(toBedId).orElseThrow(() -> BusinessException.rule("目标床位不存在或已停用"));
        if (isOccupied(toBedId)) {
            throw new BusinessException(ErrorCode.BED_OCCUPIED, "目标床位已被占用");
        }
        Long fromBedId = residency.getBedId();
        residency.setBedId(toBedId);
        residency.setSince(LocalDateTime.now(clock));
        try {
            if (residencyMapper.updateById(residency) != 1) {
                throw BusinessException.conflict("入住关系已被其他操作更新，请刷新后重试");
            }
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.BED_OCCUPIED, "目标床位已被并发占用，请刷新");
        }
        BedTransferRecord transfer = new BedTransferRecord();
        transfer.setAdmissionId(admissionId);
        transfer.setFromBedId(fromBedId);
        transfer.setToBedId(toBedId);
        transfer.setTransferAt(LocalDateTime.now(clock));
        transfer.setReason(reason);
        transfer.setOperatedBy(actorId);
        transferMapper.insert(transfer);
        events.publishEvent(new CacheInvalidationEvent(this));
    }

    /** 退住：关闭入住记录、删除当前占用，并将老人档案置为离开。 */
    @Transactional
    public void discharge(CurrentUserView actor, Long admissionId, String note) {
        AdmissionRecord record = admissionMapper.lockById(admissionId);
        if (record == null || !AdmissionRecord.STATUS_ACTIVE.equals(record.getStatus())) {
            throw BusinessException.notFound("在住记录不存在或已退住");
        }
        ActiveResidency residency = residencyMapper.lockByAdmissionId(admissionId);
        if (residency == null) {
            throw BusinessException.rule("当前入住关系异常，请刷新");
        }
        if (!residentAccessApi.lockActiveResident(record.getResidentId())) {
            throw BusinessException.conflict("老人档案状态已变化，请刷新");
        }
        if (carePlanApi.hasActivePlan(record.getResidentId())) {
            throw BusinessException.rule("请先归档该老人的护理计划，再办理退住");
        }
        if (careTaskApi.countOpenTasks(record.getResidentId()) > 0) {
            throw BusinessException.rule("请先完成或取消该老人的未完成护理任务，再办理退住");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        record.setStatus(AdmissionRecord.STATUS_DISCHARGED);
        record.setDischargeAt(now);
        if (note != null && !note.isBlank()) {
            record.setNote(note);
        }
        if (admissionMapper.updateById(record) != 1) {
            throw BusinessException.conflict("入住记录已被其他操作更新，请刷新后重试");
        }
        if (residencyMapper.deleteById(residency.getId()) != 1) {
            throw BusinessException.conflict("入住关系已被其他操作更新，请刷新后重试");
        }
        if (!residentAccessApi.transitionResidentStatus(record.getResidentId(), "ACTIVE", "LEFT")) {
            throw BusinessException.conflict("老人档案状态更新冲突，请刷新后重试");
        }
        auditApi.success(actor, AuditApi.Action.ADMISSION_DISCHARGE, AuditApi.ObjectType.ADMISSION,
                admissionId, record.getResidentId(),
                new AuditApi.Metadata(null, null, AdmissionRecord.STATUS_ACTIVE, AdmissionRecord.STATUS_DISCHARGED));
        events.publishEvent(new CacheInvalidationEvent(this));
    }

    public List<AdmissionView> historyOf(CurrentUserView actor, Long residentId) {
        return admissionMapper.selectList(Wrappers.<AdmissionRecord>lambdaQuery()
                        .eq(AdmissionRecord::getResidentId, residentId)
                        .orderByDesc(AdmissionRecord::getAdmitAt))
                .stream().map(record -> toView(actor, record)).toList();
    }

    public BedOptions availableBeds() {
        List<Long> occupied = residencyMapper.selectList(Wrappers.<ActiveResidency>lambdaQuery())
                .stream().map(ActiveResidency::getBedId).toList();
        List<BedOption> options = new ArrayList<>();
        for (var bed : facilityApi.listEnabledBeds()) {
            if (!occupied.contains(bed.bedId())) options.add(new BedOption(bed.bedId(), bed.bedLabel()));
        }
        return new BedOptions(options);
    }

    private boolean isOccupied(Long bedId) {
        return residencyMapper.selectCount(Wrappers.<ActiveResidency>lambdaQuery()
                .eq(ActiveResidency::getBedId, bedId)) > 0;
    }

    public AdmissionView currentOf(CurrentUserView actor, Long residentId) {
        ActiveResidency residency = residencyMapper.selectOne(Wrappers.<ActiveResidency>lambdaQuery()
                .eq(ActiveResidency::getResidentId, residentId).last("LIMIT 1"));
        if (residency == null) {
            return null;
        }
        return toView(actor, admissionMapper.selectById(residency.getAdmissionId()));
    }

    private AdmissionView toView(CurrentUserView actor, AdmissionRecord record) {
        if (record == null) {
            return null;
        }
        ActiveResidency residency = residencyMapper.selectOne(Wrappers.<ActiveResidency>lambdaQuery()
                .eq(ActiveResidency::getAdmissionId, record.getId()).last("LIMIT 1"));
        Long bedId = residency == null ? null : residency.getBedId();
        String bedLabel = bedId == null ? null : facilityApi.bedLabel(bedId).orElse(null);
        String residentName = residentAccessApi.visibleNames(actor.id(), actor.isSupervisor(),
                List.of(record.getResidentId())).get(record.getResidentId());
        return new AdmissionView(record.getId(), record.getResidentId(), residentName,
                bedId, bedLabel, record.getAdmitAt() == null ? null : record.getAdmitAt().format(TS),
                record.getDischargeAt() == null ? null : record.getDischargeAt().format(TS),
                record.getStatus(), record.getNote());
    }
}
