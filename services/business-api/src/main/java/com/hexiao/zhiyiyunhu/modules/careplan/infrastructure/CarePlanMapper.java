package com.hexiao.zhiyiyunhu.modules.careplan.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hexiao.zhiyiyunhu.modules.careplan.domain.CarePlan;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface CarePlanMapper extends BaseMapper<CarePlan> {
}
