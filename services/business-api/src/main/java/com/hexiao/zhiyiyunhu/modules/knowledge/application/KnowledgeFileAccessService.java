package com.hexiao.zhiyiyunhu.modules.knowledge.application;

import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi;
import com.hexiao.zhiyiyunhu.modules.file.api.FileGrantApi;
import com.hexiao.zhiyiyunhu.modules.file.api.FileGrantApi.FileGrantClaims;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.knowledge.domain.KnowledgeDocument;
import com.hexiao.zhiyiyunhu.modules.knowledge.domain.KnowledgeVersion;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Objects;
import org.springframework.stereotype.Service;

/** 知识版本的描述符、短期授权和原件读取；每次操作都重新校验不可变绑定。 */
@Service
public class KnowledgeFileAccessService {

    public static final String BUSINESS_TYPE = "KNOWLEDGE";
    public static final String GRANT_AUDIENCE = "KNOWLEDGE";
    public static final String GRANT_HEADER = "X-File-Grant";

    private final KnowledgeService knowledgeService;
    private final FileAccessApi fileAccessApi;
    private final FileGrantApi fileGrantApi;

    public KnowledgeFileAccessService(KnowledgeService knowledgeService, FileAccessApi fileAccessApi,
                                      FileGrantApi fileGrantApi) {
        this.knowledgeService = knowledgeService;
        this.fileAccessApi = fileAccessApi;
        this.fileGrantApi = fileGrantApi;
    }

    public KnowledgeSource source(Long versionId) {
        KnowledgeVersion version = knowledgeService.requireVersion(versionId);
        KnowledgeDocument document = knowledgeService.requireDocument(version.getDocumentId());
        if (version.getFileId() == null) {
            return new KnowledgeSource(version.getId(), document.getId(), version.getVersionNo(), document.getTitle(),
                    version.getSourceText() == null ? "" : version.getSourceText(), 0L, false,
                    null, null, 0, null);
        }
        BoundFile bound = boundFile(version, false);
        return new KnowledgeSource(version.getId(), document.getId(), version.getVersionNo(), document.getTitle(),
                "", version.getFileId(), true, bound.meta.originalName(), bound.meta.contentType(),
                bound.meta.sizeBytes(), version.getFileSha256());
    }

    public String issueGrant(Long versionId) {
        KnowledgeVersion version = knowledgeService.requireVersion(versionId);
        BoundFile bound = boundFile(version, true);
        return fileGrantApi.issue(GRANT_AUDIENCE, version.getDocumentId(), version.getId(),
                bound.meta.id(), bound.versionSha);
    }

    public KnowledgeFileContent openInternal(Long versionId, String grant) {
        FileGrantClaims claims = fileGrantApi.verify(grant, GRANT_AUDIENCE);
        KnowledgeVersion version = knowledgeService.requireVersion(versionId);
        BoundFile bound = boundFile(version, true);
        if (!Objects.equals(claims.businessId(), version.getDocumentId())
                || !Objects.equals(claims.versionId(), version.getId())
                || !Objects.equals(claims.fileId(), bound.meta.id())
                || !sameDigest(claims.sha256(), bound.versionSha)) {
            throw BusinessException.forbidden("文件授权与知识版本不匹配");
        }
        return open(bound);
    }

    public KnowledgeFileContent openForActor(Long versionId, CurrentUserView actor) {
        boolean canManage = actor.hasPermission("knowledge:manage");
        if (!canManage && !actor.hasPermission("knowledge:read")) {
            throw BusinessException.forbidden("没有读取知识文件的权限");
        }
        // content 同时校验文档发布状态、activeVersionId、READY 与历史/草稿管理权限。
        knowledgeService.content(versionId, canManage);
        KnowledgeVersion version = knowledgeService.requireVersion(versionId);
        return open(boundFile(version, true));
    }

    private BoundFile boundFile(KnowledgeVersion version, boolean requireDigest) {
        if (version.getFileId() == null) {
            throw BusinessException.notFound("该知识版本没有原始文件");
        }
        FileAccessApi.FileMeta meta = fileAccessApi.find(version.getFileId())
                .orElseThrow(() -> BusinessException.notFound("知识原始文件不存在"));
        if (!fileAccessApi.isAttachedTo(version.getFileId(), BUSINESS_TYPE, version.getDocumentId())) {
            throw BusinessException.forbidden("知识文件的业务绑定已失效");
        }
        String versionSha = version.getFileSha256();
        if (versionSha == null || versionSha.isBlank()) {
            if (requireDigest) {
                throw BusinessException.conflict("历史知识版本缺少文件摘要，不能授权读取，请重新上传");
            }
        } else if (!sameDigest(versionSha, meta.sha256())) {
            throw BusinessException.conflict("知识文件摘要与不可变版本不一致");
        }
        return new BoundFile(meta, versionSha == null ? null : versionSha.toLowerCase(Locale.ROOT));
    }

    private KnowledgeFileContent open(BoundFile bound) {
        return new KnowledgeFileContent(bound.meta, bound.versionSha, fileAccessApi.openStream(bound.meta.id()));
    }

    private boolean sameDigest(String left, String right) {
        if (left == null || right == null) {
            return false;
        }
        return MessageDigest.isEqual(left.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII),
                right.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
    }

    private record BoundFile(FileAccessApi.FileMeta meta, String versionSha) {
    }

    public record KnowledgeSource(Long versionId, Long documentId, Integer versionNo, String title,
                                  String sourceText, Long fileId, boolean hasFile, String originalName,
                                  String contentType, long sizeBytes, String sha256) {
    }

    public record KnowledgeFileContent(FileAccessApi.FileMeta file, String sha256, InputStream content) {
    }
}
