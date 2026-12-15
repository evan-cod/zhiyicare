package com.hexiao.zhiyiyunhu.modules.careplan.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hexiao.zhiyiyunhu.modules.careplan.domain.CareItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CareItemMapper extends BaseMapper<CareItem> {
    @Select("SELECT * FROM care_item WHERE id = #{id} FOR UPDATE")
    CareItem lockById(@Param("id") Long id);
}
