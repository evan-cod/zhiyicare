package com.hexiao.zhiyiyunhu.modules.careplan.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hexiao.zhiyiyunhu.modules.careplan.domain.CarePlan;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CarePlanMapper extends BaseMapper<CarePlan> {
    @Select("SELECT * FROM care_plan WHERE id = #{planId} FOR UPDATE")
    CarePlan lockById(@Param("planId") Long planId);
}
