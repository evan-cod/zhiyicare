package com.hexiao.zhiyiyunhu.modules.identity.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import com.hexiao.zhiyiyunhu.modules.identity.domain.SysRole;

@Mapper
public interface RoleMapper extends BaseMapper<SysRole> {
}
