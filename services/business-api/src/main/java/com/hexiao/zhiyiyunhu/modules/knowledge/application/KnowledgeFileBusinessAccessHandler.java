package com.hexiao.zhiyiyunhu.modules.knowledge.application;

import com.hexiao.zhiyiyunhu.modules.file.api.FileBusinessAccessHandler;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import org.springframework.stereotype.Component;

/** 通用文件元数据/内容端点的知识业务授权，不跨模块读取其他 Mapper。 */
@Component
public class KnowledgeFileBusinessAccessHandler implements FileBusinessAccessHandler {

    private final KnowledgeService knowledgeService;

    public KnowledgeFileBusinessAccessHandler(KnowledgeService knowledgeService) {
        this.knowledgeService = knowledgeService;
    }

    @Override
    public String businessType() {
        return KnowledgeFileAccessService.BUSINESS_TYPE;
    }

    @Override
    public void requireReadable(CurrentUserView actor, Long businessId) {
        knowledgeService.requireFileReadable(actor, businessId, null);
    }

    @Override
    public void requireReadable(CurrentUserView actor, Long businessId, Long fileId) {
        knowledgeService.requireFileReadable(actor, businessId, fileId);
    }
}
