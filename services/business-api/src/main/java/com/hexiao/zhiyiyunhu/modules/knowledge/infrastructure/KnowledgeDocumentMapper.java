package com.hexiao.zhiyiyunhu.modules.knowledge.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hexiao.zhiyiyunhu.modules.knowledge.domain.KnowledgeDocument;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface KnowledgeDocumentMapper extends BaseMapper<KnowledgeDocument> {

    @Select("SELECT * FROM knowledge_document WHERE id = #{id} FOR UPDATE")
    KnowledgeDocument selectByIdForUpdate(Long id);
}
