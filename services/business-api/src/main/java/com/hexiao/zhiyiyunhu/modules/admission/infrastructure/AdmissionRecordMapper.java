package com.hexiao.zhiyiyunhu.modules.admission.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hexiao.zhiyiyunhu.modules.admission.domain.AdmissionRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AdmissionRecordMapper extends BaseMapper<AdmissionRecord> {

    @Select("SELECT * FROM admission_record WHERE id = #{id} FOR UPDATE")
    AdmissionRecord lockById(@Param("id") Long id);
}
