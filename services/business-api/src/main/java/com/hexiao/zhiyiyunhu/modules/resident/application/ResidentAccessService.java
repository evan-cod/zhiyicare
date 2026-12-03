package com.hexiao.zhiyiyunhu.modules.resident.application;

import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;

import com.hexiao.zhiyiyunhu.modules.resident.infrastructure.ResidentAssignmentMapper;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class ResidentAccessService implements ResidentAccessApi {

    private final ResidentAssignmentMapper assignmentMapper;

    public ResidentAccessService(ResidentAssignmentMapper assignmentMapper) {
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
    public boolean canAccess(Long actorId, boolean supervisor, Long residentId) {
        if (supervisor) {
            return true;
        }
        return assignmentMapper.countActive(residentId, actorId) > 0;
    }
}
