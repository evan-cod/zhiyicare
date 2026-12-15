package com.hexiao.zhiyiyunhu.modules.careplan.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hexiao.zhiyiyunhu.modules.careplan.domain.CarePlanItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CarePlanItemMapper extends BaseMapper<CarePlanItem> {
    @Select("SELECT COUNT(*) FROM care_plan_item i JOIN care_plan p ON p.id=i.plan_id "
            + "WHERE i.care_item_id=#{careItemId} AND p.status='ACTIVE'")
    long countActivePlanReferences(@Param("careItemId") Long careItemId);
}
