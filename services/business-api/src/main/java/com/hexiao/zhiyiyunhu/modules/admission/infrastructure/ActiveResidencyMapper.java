package com.hexiao.zhiyiyunhu.modules.admission.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hexiao.zhiyiyunhu.modules.admission.domain.ActiveResidency;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ActiveResidencyMapper extends BaseMapper<ActiveResidency> {

    @Select("SELECT * FROM active_residency WHERE admission_id = #{admissionId} FOR UPDATE")
    ActiveResidency lockByAdmissionId(@Param("admissionId") Long admissionId);
}
