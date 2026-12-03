package com.hexiao.zhiyiyunhu.modules.file.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hexiao.zhiyiyunhu.modules.file.domain.FileObject;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface FileObjectMapper extends BaseMapper<FileObject> {
}
