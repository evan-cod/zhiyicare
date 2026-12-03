package com.hexiao.zhiyiyunhu.modules.identity.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import com.hexiao.zhiyiyunhu.modules.identity.domain.SysPermission;

@Mapper
public interface PermissionMapper extends BaseMapper<SysPermission> {
}
