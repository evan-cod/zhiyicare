package com.hexiao.zhiyiyunhu.modules.resident.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.modules.resident.domain.Resident;
import com.hexiao.zhiyiyunhu.modules.resident.infrastructure.ResidentMapper;

import com.hexiao.zhiyiyunhu.modules.resident.infrastructure.ResidentAssignmentMapper;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class ResidentAccessService implements ResidentAccessApi {

    private final ResidentAssignmentMapper assignmentMapper;

    private final ResidentMapper residents;

    public ResidentAccessService(ResidentAssignmentMapper assignmentMapper, ResidentMapper residents) {
        this.residents = residents;
        this.assignmentMapper = assignmentMapper;
    }

    @Override
    public List<Long> scopedResidentIds(Long actorId, boolean supervisor) {
        if (supervisor) {
            return null;
        }
        return assignmentMapper.selectActiveResidentIds(actorId);
    }

    @Override
    public Map<Long, String> visibleNames(Long actorId, boolean supervisor, List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        var query = Wrappers.<Resident>lambdaQuery().select(Resident::getId, Resident::getName).in(Resident::getId, ids);
        if (!supervisor) {
            List<Long> allowed = scopedResidentIds(actorId, false);
            if (allowed == null || allowed.isEmpty()) return Map.of();
            query.in(Resident::getId, allowed);
        }
        return residents.selectList(query).stream().collect(Collectors.toMap(Resident::getId, Resident::getName));
    }

    @Override
    public String lockResidentStatus(Long residentId) {
        return residentId == null ? null : residents.lockStatus(residentId);
    }

    @Override
    public boolean transitionResidentStatus(Long residentId, String expectedStatus, String newStatus) {
        return residents.transitionStatus(residentId, expectedStatus, newStatus) == 1;
    }

    @Override
    public boolean lockActiveResident(Long residentId) {
        return "ACTIVE".equals(lockResidentStatus(residentId));
    }

    @Override
    public boolean canAccess(Long actorId, boolean supervisor, Long residentId) {
        if (supervisor) {
            return true;
        }
        return assignmentMapper.countActive(residentId, actorId) > 0;
    }
}
