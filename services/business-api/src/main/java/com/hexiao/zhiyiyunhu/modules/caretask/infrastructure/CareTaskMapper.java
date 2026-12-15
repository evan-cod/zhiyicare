package com.hexiao.zhiyiyunhu.modules.caretask.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hexiao.zhiyiyunhu.modules.caretask.domain.CareTask;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CareTaskMapper extends BaseMapper<CareTask> {
    @Select("SELECT COUNT(*) FROM care_task WHERE resident_id = #{residentId} "
            + "AND status IN ('PENDING','IN_PROGRESS')")
    long countOpenByResident(@Param("residentId") Long residentId);
}
