package com.hexiao.zhiyiyunhu.modules.knowledge.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi;
import com.hexiao.zhiyiyunhu.modules.knowledge.api.KnowledgeApi;
import com.hexiao.zhiyiyunhu.modules.knowledge.domain.KnowledgeDocument;
import com.hexiao.zhiyiyunhu.modules.knowledge.domain.KnowledgeVersion;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.ActiveVersionView;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.CreateDocumentRequest;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.CreateVersionRequest;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.DocumentListItem;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.DocumentView;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.VersionView;
import com.hexiao.zhiyiyunhu.modules.knowledge.infrastructure.KnowledgeDocumentMapper;
import com.hexiao.zhiyiyunhu.modules.knowledge.infrastructure.KnowledgeVersionMapper;
import com.hexiao.zhiyiyunhu.platform.ai.AiServiceClient;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 知识文档与版本。
 *
 * 关键约束：
 * - 版本状态分两条线：导入状态（READY 表示向量已生成）和发布状态（PUBLISHED 才可被检索）。
 *   READY 不等于已发布，这是"回答只基于已发布内容"的保证。
 * - 发布新版本时，旧版本转 RETIRED，但记录保留，历史引用仍可回溯。
 */
@Service
public class KnowledgeService implements KnowledgeApi {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final KnowledgeDocumentMapper documentMapper;
    private final KnowledgeVersionMapper versionMapper;
    private final FileAccessApi fileAccessApi;
    private final AiServiceClient aiClient;
    private final Clock clock;

    public KnowledgeService(KnowledgeDocumentMapper documentMapper, KnowledgeVersionMapper versionMapper,
                            FileAccessApi fileAccessApi, AiServiceClient aiClient, Clock clock) {
        this.documentMapper = documentMapper;
        this.versionMapper = versionMapper;
        this.fileAccessApi = fileAccessApi;
        this.aiClient = aiClient;
        this.clock = clock;
    }

    @Transactional
    public Long createDocument(Long actorId, CreateDocumentRequest req) {
        if (documentMapper.selectCount(Wrappers.<KnowledgeDocument>lambdaQuery()
                .eq(KnowledgeDocument::getTitle, req.title().trim())) > 0) {
            throw BusinessException.conflict("同名文档已存在");
        }
        KnowledgeDocument doc = new KnowledgeDocument();
        doc.setTitle(req.title().trim());
        doc.setDescription(req.description());
        doc.setCategory(req.category() == null || req.category().isBlank() ? "SOP" : req.category());
        doc.setStatus(KnowledgeDocument.DRAFT);
        doc.setCreatedBy(actorId);
        documentMapper.insert(doc);
        return doc.getId();
    }

    /** 新建内容版本，初始为待导入。 */
    @Transactional
    public Long createVersion(Long actorId, Long documentId, CreateVersionRequest req) {
        KnowledgeDocument doc = requireDocument(documentId);
        boolean hasText = req.sourceText() != null && !req.sourceText().isBlank();
        if (!hasText && req.fileId() == null) {
            throw BusinessException.rule("请提供文档文本或上传文件");
        }
        if (req.fileId() != null) {
            fileAccessApi.find(req.fileId()).orElseThrow(() -> BusinessException.notFound("文件不存在"));
            fileAccessApi.attach("KNOWLEDGE", documentId, List.of(req.fileId()));
        }
        int nextNo = versionMapper.selectList(Wrappers.<KnowledgeVersion>lambdaQuery()
                        .eq(KnowledgeVersion::getDocumentId, documentId))
                .stream().map(KnowledgeVersion::getVersionNo).max(Integer::compareTo).orElse(0) + 1;
        KnowledgeVersion version = new KnowledgeVersion();
        version.setDocumentId(doc.getId());
        version.setVersionNo(nextNo);
        version.setFileId(req.fileId());
        version.setSourceText(req.sourceText());
        version.setIngestStatus(KnowledgeVersion.PENDING);
        version.setPublishStatus(KnowledgeVersion.UNPUBLISHED);
        version.setChunkCount(0);
        version.setCreatedBy(actorId);
        versionMapper.insert(version);
        // 触发导入。失败不回滚版本创建：版本保留，状态可重试，避免用户丢失内容
        triggerIngest(version.getId());
        return version.getId();
    }

    /** 通知 AI 服务执行导入；失败时版本停在 PENDING，可由主管重试。 */
    private void triggerIngest(Long versionId) {
        try {
            aiClient.post("/internal/v1/knowledge-jobs", java.util.Map.of("versionId", versionId));
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(KnowledgeService.class)
                    .warn("触发知识导入失败 versionId={}: {}", versionId, e.getMessage());
            versionMapper.updateById(setErrorMessage(versionId, "导入服务暂不可用：" + e.getMessage()));
        }
    }

    private KnowledgeVersion setErrorMessage(Long versionId, String message) {
        KnowledgeVersion v = versionMapper.selectById(versionId);
        if (v != null) {
            v.setErrorMessage(message);
        }
        return v;
    }

    /** 导入完成（由 Python 回调驱动）：READY 只代表向量就绪，仍需主管发布。 */
    @Transactional
    public void markReady(Long versionId, int chunkCount, String embeddingModel, String profile) {
        KnowledgeVersion version = versionMapper.selectById(versionId);
        if (version == null) {
            throw BusinessException.notFound("知识版本不存在");
        }
        version.setIngestStatus(KnowledgeVersion.READY);
        version.setChunkCount(chunkCount);
        version.setEmbeddingModel(embeddingModel);
        version.setEmbeddingProfile(profile);
        version.setReadyAt(LocalDateTime.now(clock));
        version.setErrorMessage(null);
        versionMapper.updateById(version);
    }

    @Transactional
    public void markFailed(Long versionId, String message) {
        KnowledgeVersion version = versionMapper.selectById(versionId);
        if (version == null) {
            return;
        }
        version.setIngestStatus(KnowledgeVersion.FAILED);
        version.setErrorMessage(message == null ? "导入失败" : message.substring(0, Math.min(message.length(), 480)));
        versionMapper.updateById(version);
    }

    /** 发布：旧版本转 RETIRED，本文档指向新版本。只允许 READY 版本发布。 */
    @Transactional
    public void publish(Long versionId) {
        KnowledgeVersion version = versionMapper.selectById(versionId);
        if (version == null) {
            throw BusinessException.notFound("知识版本不存在");
        }
        if (!KnowledgeVersion.READY.equals(version.getIngestStatus())) {
            throw BusinessException.rule("只有导入完成（READY）的版本可以发布");
        }
        KnowledgeDocument doc = requireDocument(version.getDocumentId());
        versionMapper.selectList(Wrappers.<KnowledgeVersion>lambdaQuery()
                        .eq(KnowledgeVersion::getDocumentId, doc.getId())
                        .eq(KnowledgeVersion::getPublishStatus, KnowledgeVersion.PUBLISHED))
                .forEach(old -> {
                    old.setPublishStatus(KnowledgeVersion.RETIRED);
                    old.setRetiredAt(LocalDateTime.now(clock));
                    versionMapper.updateById(old);
                });
        version.setPublishStatus(KnowledgeVersion.PUBLISHED);
        version.setPublishedAt(LocalDateTime.now(clock));
        versionMapper.updateById(version);

        doc.setActiveVersionId(version.getId());
        doc.setStatus(KnowledgeDocument.PUBLISHED);
        documentMapper.updateById(doc);
    }

    /** 下线：文档不再被检索，但历史版本与引用保留。 */
    @Transactional
    public void unpublish(Long documentId) {
        KnowledgeDocument doc = requireDocument(documentId);
        if (doc.getActiveVersionId() != null) {
            KnowledgeVersion active = versionMapper.selectById(doc.getActiveVersionId());
            if (active != null) {
                active.setPublishStatus(KnowledgeVersion.RETIRED);
                active.setRetiredAt(LocalDateTime.now(clock));
                versionMapper.updateById(active);
            }
        }
        doc.setActiveVersionId(null);
        doc.setStatus(KnowledgeDocument.UNPUBLISHED);
        documentMapper.updateById(doc);
    }

    public List<DocumentListItem> list() {
        return documentMapper.selectList(Wrappers.<KnowledgeDocument>lambdaQuery()
                        .orderByDesc(KnowledgeDocument::getUpdatedAt))
                .stream().map(doc -> {
                    KnowledgeVersion active = doc.getActiveVersionId() == null ? null
                            : versionMapper.selectById(doc.getActiveVersionId());
                    return new DocumentListItem(doc.getId(), doc.getTitle(), doc.getCategory(), doc.getStatus(),
                            active == null ? null : active.getVersionNo(),
                            active == null ? 0 : active.getChunkCount(),
                            doc.getUpdatedAt() == null ? null : doc.getUpdatedAt().format(TS));
                }).toList();
    }

    public DocumentView get(Long documentId) {
        KnowledgeDocument doc = requireDocument(documentId);
        List<VersionView> versions = versionMapper.selectList(Wrappers.<KnowledgeVersion>lambdaQuery()
                        .eq(KnowledgeVersion::getDocumentId, documentId)
                        .orderByDesc(KnowledgeVersion::getVersionNo))
                .stream().map(v -> new VersionView(v.getId(), v.getVersionNo(), v.getIngestStatus(),
                        v.getPublishStatus(), v.getChunkCount(), v.getEmbeddingModel(), v.getErrorMessage(),
                        v.getCreatedAt() == null ? null : v.getCreatedAt().format(TS),
                        v.getPublishedAt() == null ? null : v.getPublishedAt().format(TS),
                        v.getFileId() != null)).toList();
        ActiveVersionView active = null;
        if (doc.getActiveVersionId() != null) {
            KnowledgeVersion v = versionMapper.selectById(doc.getActiveVersionId());
            if (v != null) {
                active = new ActiveVersionView(v.getId(), v.getVersionNo(), v.getChunkCount(),
                        v.getPublishedAt() == null ? null : v.getPublishedAt().format(TS));
            }
        }
        return new DocumentView(doc.getId(), doc.getTitle(), doc.getDescription(), doc.getCategory(),
                doc.getStatus(), doc.getActiveVersionId(), active, versions,
                doc.getUpdatedAt() == null ? null : doc.getUpdatedAt().format(TS));
    }

    @Override
    public List<PublishedVersion> publishedVersions() {
        return versionMapper.selectList(Wrappers.<KnowledgeVersion>lambdaQuery()
                        .eq(KnowledgeVersion::getPublishStatus, KnowledgeVersion.PUBLISHED))
                .stream()
                .filter(v -> KnowledgeVersion.READY.equals(v.getIngestStatus()) && v.getChunkCount() > 0)
                .map(v -> {
                    KnowledgeDocument doc = documentMapper.selectById(v.getDocumentId());
                    return doc == null ? null
                            : new PublishedVersion(doc.getId(), doc.getTitle(), v.getVersionNo());
                })
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    public KnowledgeVersion requireVersion(Long versionId) {
        KnowledgeVersion version = versionMapper.selectById(versionId);
        if (version == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "知识版本不存在");
        }
        return version;
    }

    public KnowledgeDocument requireDocument(Long documentId) {
        KnowledgeDocument doc = documentMapper.selectById(documentId);
        if (doc == null) {
            throw BusinessException.notFound("知识文档不存在");
        }
        return doc;
    }
}
