package com.hexiao.zhiyiyunhu.modules.knowledge.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.knowledge.api.KnowledgeApi;
import com.hexiao.zhiyiyunhu.modules.knowledge.domain.KnowledgeDocument;
import com.hexiao.zhiyiyunhu.modules.knowledge.domain.KnowledgeVersion;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.ActiveVersionView;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.CreateDocumentRequest;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.CreateVersionRequest;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.CreatedDocument;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.IndexVersion;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.DocumentListItem;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.DocumentView;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.VersionView;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.ContentView;
import com.hexiao.zhiyiyunhu.modules.knowledge.infrastructure.KnowledgeDocumentMapper;
import com.hexiao.zhiyiyunhu.modules.knowledge.infrastructure.KnowledgeVersionMapper;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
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
    private final Clock clock;

    public KnowledgeService(KnowledgeDocumentMapper documentMapper, KnowledgeVersionMapper versionMapper,
                            FileAccessApi fileAccessApi, Clock clock) {
        this.documentMapper = documentMapper;
        this.versionMapper = versionMapper;
        this.fileAccessApi = fileAccessApi;
        this.clock = clock;
    }

    @Transactional
    public Long createDocument(Long actorId, CreateDocumentRequest req) {
        return insertDocument(actorId, req).getId();
    }

    @Transactional
    public CreatedDocument createWithText(Long actorId, CreateDocumentRequest req, String text) {
        KnowledgeDocument doc = insertDocument(actorId, req);
        Long versionId = insertVersion(actorId, doc, 1, new CreateVersionRequest(text, null, true, null));
        return new CreatedDocument(doc.getId(), versionId);
    }

    /** PDF/DOCX 原件先处于 STAGED；文档、初版和文件绑定在同一事务内提交。 */
    @Transactional
    public CreatedDocument createWithFile(Long actorId, CreateDocumentRequest req, Long fileId) {
        KnowledgeDocument doc = insertDocument(actorId, req);
        Long versionId = insertVersion(actorId, doc, 1, new CreateVersionRequest(null, fileId, true, null));
        return new CreatedDocument(doc.getId(), versionId);
    }

    private KnowledgeDocument insertDocument(Long actorId, CreateDocumentRequest req) {
        KnowledgeDocument doc = new KnowledgeDocument();
        doc.setTitle(req.title().trim());
        doc.setDescription(req.description());
        doc.setCategory(req.category() == null || req.category().isBlank() ? "SOP" : req.category());
        doc.setStatus(KnowledgeDocument.DRAFT);
        doc.setCreatedBy(actorId);
        try {
            documentMapper.insert(doc);
        } catch (DuplicateKeyException e) {
            throw BusinessException.conflict("同名文档已存在");
        }
        return doc;
    }

    @Transactional
    public Long createVersion(Long actorId, Long documentId, CreateVersionRequest req) {
        KnowledgeDocument doc = lockDocument(documentId);
        KnowledgeVersion latest = latestVersion(documentId);
        if (req.baseVersionId() != null
                && !req.baseVersionId().equals(latest == null ? 0L : latest.getId())) {
            throw new BusinessException(ErrorCode.VERSION_CONFLICT, "正文已有更新，请刷新后重试");
        }
        int nextNo = latest == null ? 1 : latest.getVersionNo() + 1;
        if (Boolean.TRUE.equals(req.autoPublish())) {
            versionMapper.update(null, Wrappers.<KnowledgeVersion>lambdaUpdate()
                    .eq(KnowledgeVersion::getDocumentId, documentId)
                    .eq(KnowledgeVersion::getAutoPublish, true)
                    .set(KnowledgeVersion::getAutoPublish, false)
                    .set(KnowledgeVersion::getPublishStatus, KnowledgeVersion.RETIRED)
                    .set(KnowledgeVersion::getRetiredAt, LocalDateTime.now(clock)));
        }
        return insertVersion(actorId, doc, nextNo, req);
    }

    private Long insertVersion(Long actorId, KnowledgeDocument doc, int nextNo, CreateVersionRequest req) {
        boolean hasText = req.sourceText() != null && !req.sourceText().isBlank();
        if (hasText == (req.fileId() != null)) {
            throw BusinessException.rule("请提供正文或文件，两者只能选一");
        }
        String fileSha256 = null;
        if (req.fileId() != null) {
            FileAccessApi.FileMeta file = fileAccessApi.find(req.fileId())
                    .orElseThrow(() -> BusinessException.notFound("文件不存在"));
            if (!actorId.equals(file.ownerUserId())) {
                throw BusinessException.forbidden("无权使用该文件");
            }
            if (file.sha256() == null || !file.sha256().matches("^[0-9a-fA-F]{64}$")) {
                throw BusinessException.rule("文件摘要缺失，请重新上传后再创建版本");
            }
            fileAccessApi.attach(actorId, "KNOWLEDGE_SOURCE", "KNOWLEDGE", doc.getId(), List.of(req.fileId()));
            fileSha256 = file.sha256().toLowerCase(java.util.Locale.ROOT);
        }
        KnowledgeVersion version = new KnowledgeVersion();
        version.setDocumentId(doc.getId());
        version.setVersionNo(nextNo);
        version.setFileId(req.fileId());
        version.setFileSha256(fileSha256);
        version.setSourceText(hasText ? req.sourceText() : null);
        version.setIngestStatus(KnowledgeVersion.PENDING);
        version.setPublishStatus(KnowledgeVersion.UNPUBLISHED);
        version.setAutoPublish(Boolean.TRUE.equals(req.autoPublish()));
        version.setChunkCount(0);
        version.setCreatedBy(actorId);
        versionMapper.insert(version);
        return version.getId();
    }

    private KnowledgeVersion latestVersion(Long documentId) {
        return versionMapper.selectOne(Wrappers.<KnowledgeVersion>lambdaQuery()
                .select(KnowledgeVersion::getId, KnowledgeVersion::getVersionNo, KnowledgeVersion::getIngestStatus)
                .eq(KnowledgeVersion::getDocumentId, documentId)
                .orderByDesc(KnowledgeVersion::getVersionNo).last("LIMIT 1"));
    }

    private void cancelAutoPublish(Long documentId) {
        versionMapper.update(null, Wrappers.<KnowledgeVersion>lambdaUpdate()
                .eq(KnowledgeVersion::getDocumentId, documentId)
                .eq(KnowledgeVersion::getAutoPublish, true)
                .set(KnowledgeVersion::getAutoPublish, false));
    }

    @Transactional
    public boolean markStarted(Long versionId) {
        KnowledgeVersion version = versionMapper.selectById(versionId);
        if (version == null || KnowledgeVersion.RETIRED.equals(version.getPublishStatus())) {
            return false;
        }
        if (KnowledgeVersion.READY.equals(version.getIngestStatus())) {
            return true;
        }
        return versionMapper.update(null, Wrappers.<KnowledgeVersion>lambdaUpdate()
                .eq(KnowledgeVersion::getId, versionId)
                .in(KnowledgeVersion::getIngestStatus, KnowledgeVersion.PENDING, KnowledgeVersion.RUNNING)
                .ne(KnowledgeVersion::getPublishStatus, KnowledgeVersion.RETIRED)
                .set(KnowledgeVersion::getIngestStatus, KnowledgeVersion.RUNNING)) > 0;
    }

    @Transactional
    public boolean markReady(Long versionId, int chunkCount, String embeddingModel, String profile) {
        KnowledgeVersion beforeLock = versionMapper.selectById(versionId);
        if (beforeLock == null) return false;
        KnowledgeDocument doc = documentMapper.selectByIdForUpdate(beforeLock.getDocumentId());
        KnowledgeVersion version = selectCurrentVersion(versionId);
        if (doc == null || version == null || KnowledgeVersion.RETIRED.equals(version.getPublishStatus())
                || KnowledgeVersion.FAILED.equals(version.getIngestStatus())) {
            return false;
        }
        versionMapper.update(null, Wrappers.<KnowledgeVersion>lambdaUpdate()
                .eq(KnowledgeVersion::getId, versionId)
                .set(KnowledgeVersion::getIngestStatus, KnowledgeVersion.READY)
                .set(KnowledgeVersion::getChunkCount, chunkCount)
                .set(KnowledgeVersion::getEmbeddingModel, embeddingModel)
                .set(KnowledgeVersion::getEmbeddingProfile, profile)
                .set(KnowledgeVersion::getReadyAt, LocalDateTime.now(clock))
                .set(KnowledgeVersion::getAutoPublish, false)
                .set(KnowledgeVersion::getErrorMessage, null));
        if (Boolean.TRUE.equals(version.getAutoPublish())) {
            publishReady(doc, version);
        }
        return true;
    }

    @Transactional
    public void markFailed(Long versionId, String code, String message) {
        String safeCode = code != null && code.matches("^[A-Z][A-Z0-9_]{1,63}$") ? code : "INGEST_FAILED";
        String safeMessage = message == null || message.isBlank() ? "索引生成失败，请检查正文或稍后重试" : message.strip();
        safeMessage = safeMessage.replaceAll("[\\p{Cntrl}&&[^\\r\\n\\t]]", " ");
        String error = safeCode + ": " + safeMessage;
        versionMapper.update(null, Wrappers.<KnowledgeVersion>lambdaUpdate()
                .eq(KnowledgeVersion::getId, versionId)
                .in(KnowledgeVersion::getIngestStatus, KnowledgeVersion.PENDING, KnowledgeVersion.RUNNING)
                .ne(KnowledgeVersion::getPublishStatus, KnowledgeVersion.RETIRED)
                .set(KnowledgeVersion::getIngestStatus, KnowledgeVersion.FAILED)
                .set(KnowledgeVersion::getErrorMessage, error.substring(0, Math.min(error.length(), 480))));
    }

    @Transactional
    public void retry(Long versionId) {
        KnowledgeVersion candidate = requireVersion(versionId);
        lockDocument(candidate.getDocumentId());
        KnowledgeVersion version = requireCurrentVersion(versionId);
        if (!KnowledgeVersion.FAILED.equals(version.getIngestStatus())
                || KnowledgeVersion.RETIRED.equals(version.getPublishStatus())) {
            throw BusinessException.rule("只能重试索引失败的版本");
        }
        versionMapper.update(null, Wrappers.<KnowledgeVersion>lambdaUpdate()
                .eq(KnowledgeVersion::getId, versionId)
                .set(KnowledgeVersion::getIngestStatus, KnowledgeVersion.PENDING)
                .set(KnowledgeVersion::getErrorMessage, null));
    }

    @Transactional
    public void publish(Long versionId) {
        KnowledgeDocument doc = lockDocument(requireVersion(versionId).getDocumentId());
        KnowledgeVersion version = requireCurrentVersion(versionId);
        if (!KnowledgeVersion.READY.equals(version.getIngestStatus())) {
            throw BusinessException.rule("只有索引完成的版本可以发布");
        }
        cancelAutoPublish(doc.getId());
        if (KnowledgeVersion.RETIRED.equals(version.getPublishStatus())) {
            versionMapper.update(null, Wrappers.<KnowledgeVersion>lambdaUpdate()
                    .eq(KnowledgeVersion::getId, versionId)
                    .set(KnowledgeVersion::getPublishStatus, KnowledgeVersion.UNPUBLISHED)
                    .set(KnowledgeVersion::getIngestStatus, KnowledgeVersion.PENDING)
                    .set(KnowledgeVersion::getAutoPublish, true));
        } else {
            publishReady(doc, version);
        }
    }

    private void publishReady(KnowledgeDocument doc, KnowledgeVersion version) {
        LocalDateTime now = LocalDateTime.now(clock);
        retirePublished(doc.getId());
        versionMapper.update(null, Wrappers.<KnowledgeVersion>lambdaUpdate()
                .eq(KnowledgeVersion::getId, version.getId())
                .set(KnowledgeVersion::getPublishStatus, KnowledgeVersion.PUBLISHED)
                .set(KnowledgeVersion::getPublishedAt, now)
                .set(KnowledgeVersion::getRetiredAt, null));
        updatePublication(doc.getId(), KnowledgeDocument.PUBLISHED, version.getId());
    }

    @Transactional
    public void unpublish(Long documentId) {
        lockDocument(documentId);
        cancelAutoPublish(documentId);
        retirePublished(documentId);
        updatePublication(documentId, KnowledgeDocument.UNPUBLISHED, null);
    }

    private void retirePublished(Long documentId) {
        versionMapper.update(null, Wrappers.<KnowledgeVersion>lambdaUpdate()
                .eq(KnowledgeVersion::getDocumentId, documentId)
                .eq(KnowledgeVersion::getPublishStatus, KnowledgeVersion.PUBLISHED)
                .set(KnowledgeVersion::getPublishStatus, KnowledgeVersion.RETIRED)
                .set(KnowledgeVersion::getRetiredAt, LocalDateTime.now(clock)));
    }

    private void updatePublication(Long documentId, String status, Long versionId) {
        documentMapper.update(null, Wrappers.<KnowledgeDocument>lambdaUpdate()
                .eq(KnowledgeDocument::getId, documentId)
                .set(KnowledgeDocument::getStatus, status)
                .set(KnowledgeDocument::getActiveVersionId, versionId));
    }

    @Transactional
    public void delete(Long documentId) {
        lockDocument(documentId);
        updatePublication(documentId, KnowledgeDocument.UNPUBLISHED, null);
        versionMapper.delete(Wrappers.<KnowledgeVersion>lambdaQuery()
                .eq(KnowledgeVersion::getDocumentId, documentId));
        documentMapper.deleteById(documentId);
    }

    public List<IndexVersion> indexPlan() {
        return versionMapper.selectList(Wrappers.<KnowledgeVersion>lambdaQuery()
                        .select(KnowledgeVersion::getId, KnowledgeVersion::getDocumentId, KnowledgeVersion::getVersionNo,
                                KnowledgeVersion::getIngestStatus, KnowledgeVersion::getChunkCount,
                                KnowledgeVersion::getEmbeddingProfile)
                        .ne(KnowledgeVersion::getPublishStatus, KnowledgeVersion.RETIRED)
                        .in(KnowledgeVersion::getIngestStatus, KnowledgeVersion.PENDING,
                                KnowledgeVersion.RUNNING, KnowledgeVersion.READY)
                        .orderByAsc(KnowledgeVersion::getId))
                .stream().map(v -> new IndexVersion(v.getId(), v.getDocumentId(), v.getVersionNo(),
                        v.getIngestStatus(), v.getChunkCount(), v.getEmbeddingProfile())).toList();
    }

    private KnowledgeDocument lockDocument(Long documentId) {
        KnowledgeDocument doc = documentMapper.selectByIdForUpdate(documentId);
        if (doc == null) throw BusinessException.notFound("知识文档不存在");
        return doc;
    }

    private KnowledgeVersion selectCurrentVersion(Long id) {
        return versionMapper.selectOne(Wrappers.<KnowledgeVersion>lambdaQuery()
                .eq(KnowledgeVersion::getId, id).last("FOR UPDATE"));
    }

    private KnowledgeVersion requireCurrentVersion(Long id) {
        KnowledgeVersion version = selectCurrentVersion(id);
        if (version == null) throw BusinessException.notFound("知识版本不存在");
        return version;
    }

    public List<DocumentListItem> list(boolean canManage) {
        return documentMapper.selectList(Wrappers.<KnowledgeDocument>lambdaQuery()
                        .orderByDesc(KnowledgeDocument::getUpdatedAt))
                .stream().map(doc -> {
                    KnowledgeVersion active = doc.getActiveVersionId() == null ? null
                            : versionMapper.selectById(doc.getActiveVersionId());
                    KnowledgeVersion latest = canManage ? latestVersion(doc.getId()) : null;
                    return new DocumentListItem(doc.getId(), doc.getTitle(), doc.getCategory(), doc.getStatus(),
                            active == null ? null : active.getVersionNo(),
                            active == null ? 0 : active.getChunkCount(),
                            doc.getUpdatedAt() == null ? null : doc.getUpdatedAt().format(TS),
                            latest == null ? null : latest.getIngestStatus());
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
    @Transactional(readOnly = true)
    public List<PublishedVersion> publishedVersions() {
        return versionMapper.selectList(Wrappers.<KnowledgeVersion>lambdaQuery()
                        .eq(KnowledgeVersion::getPublishStatus, KnowledgeVersion.PUBLISHED))
                .stream()
                .filter(v -> KnowledgeVersion.READY.equals(v.getIngestStatus()) && v.getChunkCount() > 0)
                .map(v -> {
                    KnowledgeDocument doc = documentMapper.selectById(v.getDocumentId());
                    if (doc == null || !KnowledgeDocument.PUBLISHED.equals(doc.getStatus())
                            || !v.getId().equals(doc.getActiveVersionId())) {
                        return null;
                    }
                    return new PublishedVersion(doc.getId(), doc.getTitle(), v.getVersionNo());
                })
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    @Transactional(readOnly = true)
    public ContentView content(Long versionId, boolean canManage) {
        KnowledgeVersion version = requireVersion(versionId);
        KnowledgeDocument doc = requireDocument(version.getDocumentId());
        if (!canManage && (!KnowledgeDocument.PUBLISHED.equals(doc.getStatus())
                || !versionId.equals(doc.getActiveVersionId())
                || !KnowledgeVersion.PUBLISHED.equals(version.getPublishStatus())
                || !KnowledgeVersion.READY.equals(version.getIngestStatus()))) {
            throw BusinessException.notFound("当前版本不可查看");
        }
        return new ContentView(doc.getId(), version.getId(), version.getVersionNo(), doc.getTitle(),
                version.getPublishStatus(), version.getSourceText(), version.getFileId() != null);
    }

    /** 通用文件元数据/原件下载复用同一权限：普通读者只能读当前发布 READY 版本的那个文件。 */
    @Transactional(readOnly = true)
    public void requireFileReadable(CurrentUserView actor, Long documentId, Long fileId) {
        boolean canManage = actor.hasPermission("knowledge:manage");
        if (!canManage && !actor.hasPermission("knowledge:read")) {
            throw BusinessException.forbidden("没有读取知识文件的权限");
        }
        KnowledgeDocument doc = requireDocument(documentId);
        if (canManage) {
            return;
        }
        KnowledgeVersion active = doc.getActiveVersionId() == null ? null
                : versionMapper.selectById(doc.getActiveVersionId());
        if (!KnowledgeDocument.PUBLISHED.equals(doc.getStatus()) || active == null
                || !documentId.equals(active.getDocumentId())
                || !KnowledgeVersion.PUBLISHED.equals(active.getPublishStatus())
                || !KnowledgeVersion.READY.equals(active.getIngestStatus())
                || (fileId != null && !fileId.equals(active.getFileId()))) {
            throw BusinessException.notFound("文件不存在或当前版本不可查看");
        }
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
