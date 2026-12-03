package com.hexiao.zhiyiyunhu.modules.knowledge.api;

import java.util.List;

/**
 * 知识库对外能力。问答检索只使用"已发布"版本，这是回答可信度的前提。
 */
public interface KnowledgeApi {

    record PublishedVersion(Long documentId, String title, int versionNo) {
    }

    /** 当前可用于检索的文档版本清单；未发布、已下线、导入失败的版本不在其中。 */
    List<PublishedVersion> publishedVersions();
}
