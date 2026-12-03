package com.hexiao.zhiyiyunhu.modules.admission.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hexiao.zhiyiyunhu.modules.admission.domain.AdmissionRecord;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AdmissionRecordMapper extends BaseMapper<AdmissionRecord> {
}
