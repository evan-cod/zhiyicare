package com.hexiao.zhiyiyunhu.modules.resident.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hexiao.zhiyiyunhu.modules.resident.domain.Resident;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ResidentMapper extends BaseMapper<Resident> {
}
