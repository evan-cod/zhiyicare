package com.hexiao.zhiyiyunhu.modules.knowledge.controller.internal;

import com.hexiao.zhiyiyunhu.modules.knowledge.api.KnowledgeApi;
import com.hexiao.zhiyiyunhu.modules.knowledge.application.KnowledgeFileAccessService;
import com.hexiao.zhiyiyunhu.modules.knowledge.application.KnowledgeFileAccessService.KnowledgeFileContent;
import com.hexiao.zhiyiyunhu.modules.knowledge.application.KnowledgeFileAccessService.KnowledgeSource;
import com.hexiao.zhiyiyunhu.modules.knowledge.application.KnowledgeService;
import com.hexiao.zhiyiyunhu.modules.knowledge.domain.KnowledgeVersion;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.IndexVersion;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Python 侧调用的知识计划、授权取件与索引进度接口。 */
@RestController
@RequestMapping("/internal/v1/ai/knowledge")
public class KnowledgeInternalController {

    private final KnowledgeService service;
    private final KnowledgeFileAccessService files;

    public KnowledgeInternalController(KnowledgeService service) {
        this(service, null);
    }

    @Autowired
    public KnowledgeInternalController(KnowledgeService service, KnowledgeFileAccessService files) {
        this.service = service;
        this.files = files;
    }

    /** 文本版本保留原字段；文件版本同时返回描述符，不返回存储键、URL 或授权。 */
    @GetMapping("/versions/{id}/source")
    public ApiResponse<Map<String, Object>> source(@PathVariable Long id) {
        if (files != null) {
            KnowledgeSource source = files.source(id);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("versionId", source.versionId());
            body.put("documentId", source.documentId());
            body.put("versionNo", source.versionNo());
            body.put("title", source.title());
            body.put("sourceText", source.sourceText());
            body.put("fileId", source.fileId());
            body.put("hasFile", source.hasFile());
            if (source.hasFile()) {
                body.put("originalName", source.originalName());
                body.put("contentType", source.contentType());
                body.put("sizeBytes", source.sizeBytes());
                body.put("sha256", source.sha256());
            }
            return ApiResponse.of(body);
        }
        KnowledgeVersion v = service.requireVersion(id);
        return ApiResponse.of(Map.of(
                "versionId", v.getId(),
                "documentId", v.getDocumentId(),
                "versionNo", v.getVersionNo(),
                "title", service.requireDocument(v.getDocumentId()).getTitle(),
                "sourceText", v.getSourceText() == null ? "" : v.getSourceText(),
                "fileId", v.getFileId() == null ? 0 : v.getFileId(),
                "hasFile", v.getFileId() != null));
    }

    @PostMapping("/versions/{id}/file-grant")
    public ApiResponse<Map<String, String>> fileGrant(@PathVariable Long id) {
        return ApiResponse.of(Map.of("grant", requiredFiles().issueGrant(id)));
    }

    @GetMapping("/versions/{id}/file/content")
    public void fileContent(@PathVariable Long id,
                            @RequestHeader(KnowledgeFileAccessService.GRANT_HEADER) String grant,
                            HttpServletResponse response) {
        KnowledgeFileContent file = requiredFiles().openInternal(id, grant);
        response.setContentType(file.file().contentType());
        response.setContentLengthLong(file.file().sizeBytes());
        response.setHeader("X-File-Sha256", file.sha256());
        response.setHeader("Cache-Control", "no-store");
        try (InputStream in = file.content()) {
            in.transferTo(response.getOutputStream());
        } catch (Exception e) {
            throw new IllegalStateException("知识文件读取失败", e);
        }
    }

    /** 当前可检索的发布版本清单，Python 每次检索前获取或使用短期缓存。 */
    @GetMapping("/published-versions")
    public ApiResponse<List<KnowledgeApi.PublishedVersion>> published() {
        return ApiResponse.of(service.publishedVersions());
    }

    @GetMapping("/index-plan")
    public ApiResponse<List<IndexVersion>> indexPlan() {
        return ApiResponse.of(service.indexPlan());
    }

    @PostMapping("/versions/{id}/started")
    public ApiResponse<Map<String, Boolean>> started(@PathVariable Long id) {
        return ApiResponse.of(Map.of("accepted", service.markStarted(id)));
    }

    @PostMapping("/versions/{id}/ingested")
    public ApiResponse<Map<String, Boolean>> ingested(@PathVariable Long id, @Valid @RequestBody IngestedBody body) {
        boolean accepted = service.markReady(id, body.chunkCount(), body.embeddingModel(), body.embeddingProfile());
        return ApiResponse.of(Map.of("accepted", accepted));
    }

    @PostMapping("/versions/{id}/ingest-failed")
    public ApiResponse<Void> ingestFailed(@PathVariable Long id, @RequestBody Map<String, String> body) {
        service.markFailed(id, body.get("code"), body.get("message"));
        return ApiResponse.of(null);
    }

    private KnowledgeFileAccessService requiredFiles() {
        if (files == null) {
            throw new IllegalStateException("知识文件授权服务未配置");
        }
        return files;
    }

    public record IngestedBody(@Positive int chunkCount, @NotBlank @Size(max = 64) String embeddingModel,
                               @NotBlank @Size(max = 64) String embeddingProfile) {
    }
}
