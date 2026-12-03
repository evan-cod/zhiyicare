# 向量集合计划

计划文件：knowledge_collection.schema.json、embedding_profiles.yaml、reindex_plan.md。

collection 名包含 embedding profile 版本。元数据必须含 documentId、documentVersion、chunkId、sourceFileId、contentHash、page/section。同一版本重复导入应稳定 upsert，不重复追加 chunk。禁止混用不同维度或不同模型版本。

发布是 Java 的知识版本状态决定的，不以向量已写入作为发布。下线先阻断检索，再按保留期异步清理。保存原始文件和版本参数，验证全量重建能力。
