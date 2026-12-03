package com.hexiao.zhiyiyunhu.modules.admission.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.admission.domain.ActiveResidency;
import com.hexiao.zhiyiyunhu.modules.admission.infrastructure.ActiveResidencyMapper;
import com.hexiao.zhiyiyunhu.modules.facility.api.BedOccupancyPort;
import org.springframework.stereotype.Service;

/**
 * 床位占用查询：只依赖 active_residency 表，不依赖 facility 或 admission 的应用服务。
 * facility 与 admission 都依赖它，从而避免两个模块的 service 相互注入。
 */
@Service
public class BedOccupancyQueryService implements BedOccupancyPort {

    private final ActiveResidencyMapper residencyMapper;

    public BedOccupancyQueryService(ActiveResidencyMapper residencyMapper) {
        this.residencyMapper = residencyMapper;
    }

    @Override
    public boolean isOccupied(Long bedId) {
        return residencyMapper.selectCount(Wrappers.<ActiveResidency>lambdaQuery()
                .eq(ActiveResidency::getBedId, bedId)) > 0;
    }
}
