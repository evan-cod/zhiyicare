package com.hexiao.zhiyiyunhu.modules.knowledge.controller;

import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi.FileMeta;
import com.hexiao.zhiyiyunhu.modules.file.application.FileService;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.knowledge.application.KnowledgeService;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.CreateDocumentRequest;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.CreateVersionRequest;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.CreatedDocument;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.DocumentListItem;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.DocumentView;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.ContentView;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import jakarta.validation.Valid;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/knowledge")
public class KnowledgeController {

    private static final int MAX_FILE_BYTES = 512 * 1024;
    private static final long MAX_BINARY_FILE_BYTES = 20L * 1024 * 1024;
    private static final int MAX_TEXT_LENGTH = 200_000;

    private final KnowledgeService service;
    private final PermissionChecker permissions;
    private final FileService fileService;

    public KnowledgeController(KnowledgeService service, PermissionChecker permissions) {
        this(service, permissions, null);
    }

    @Autowired
    public KnowledgeController(KnowledgeService service, PermissionChecker permissions, FileService fileService) {
        this.service = service;
        this.permissions = permissions;
        this.fileService = fileService;
    }

    @GetMapping("/documents")
    public ApiResponse<List<DocumentListItem>> list() {
        CurrentUserView user = requireReader();
        return ApiResponse.of(service.list(user.hasPermission("knowledge:manage")));
    }

    @GetMapping("/documents/{id}")
    public ApiResponse<DocumentView> get(@PathVariable Long id) {
        requireReader();
        return ApiResponse.of(service.get(id));
    }

    @GetMapping("/versions/{id}/content")
    public ApiResponse<ContentView> content(@PathVariable Long id) {
        CurrentUserView user = requireReader();
        return ApiResponse.of(service.content(id, user.hasPermission("knowledge:manage")));
    }

    @PostMapping("/documents")
    public ApiResponse<Map<String, Long>> create(@Valid @RequestBody CreateDocumentRequest request) {
        CurrentUserView user = permissions.requirePermission("knowledge:manage");
        if (request.sourceText() != null) {
            CreatedDocument doc = service.createWithText(user.id(), request, request.sourceText());
            return ApiResponse.of(Map.of("id", doc.id(), "versionId", doc.versionId()));
        }
        return ApiResponse.of(Map.of("id", service.createDocument(user.id(), request)));
    }

    @PostMapping(value = "/documents/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<CreatedDocument> upload(@RequestPart("file") MultipartFile file,
                                               @RequestParam(defaultValue = "SOP") String category) {
        CurrentUserView user = permissions.requirePermission("knowledge:manage");
        if (!List.of("SOP", "REGULATION", "TRAINING").contains(category)) {
            throw BusinessException.invalid("文档类别无效");
        }
        String name = file.getOriginalFilename();
        String basename = name == null ? "" : name.replace('\\', '/');
        basename = basename.substring(basename.lastIndexOf('/') + 1);
        String lowercase = basename.toLowerCase(Locale.ROOT);
        boolean plain = lowercase.endsWith(".md") || lowercase.endsWith(".txt");
        boolean binary = lowercase.endsWith(".pdf") || lowercase.endsWith(".docx");
        if (!plain && !binary) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA_TYPE, "请选择 Markdown、TXT、PDF 或 DOCX 文件");
        }
        String title = basename.substring(0, basename.lastIndexOf('.')).trim();
        if (title.isBlank() || title.length() > 200) {
            throw BusinessException.invalid("文件名去除扩展名后须为 1 至 200 字符");
        }
        CreateDocumentRequest request = new CreateDocumentRequest(title, null, category, null);
        if (plain) {
            if (file.getSize() > MAX_FILE_BYTES) {
                throw new BusinessException(ErrorCode.PAYLOAD_TOO_LARGE, "单个文档最多 512 KiB");
            }
            String text = readText(file);
            return ApiResponse.of(service.createWithText(user.id(), request, text));
        }
        if (file.getSize() > MAX_BINARY_FILE_BYTES) {
            throw new BusinessException(ErrorCode.PAYLOAD_TOO_LARGE, "PDF/DOCX 原件最多 20 MiB");
        }
        if (fileService == null) {
            throw new IllegalStateException("知识文件上传服务未配置");
        }
        FileMeta meta = fileService.stage(user.id(), file, "KNOWLEDGE_SOURCE");
        return ApiResponse.of(service.createWithFile(user.id(), request, meta.id()));
    }

    private String readText(MultipartFile file) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(file.getBytes())).toString();
            if (text.startsWith("\uFEFF")) text = text.substring(1);
            if (text.isBlank() || text.indexOf(0) >= 0) {
                throw BusinessException.invalid("文件须包含可读的文本正文");
            }
            if (text.length() > MAX_TEXT_LENGTH) {
                throw new BusinessException(ErrorCode.PAYLOAD_TOO_LARGE, "文档正文最多 200,000 字符");
            }
            return text;
        } catch (CharacterCodingException e) {
            throw BusinessException.invalid("请将文件另存为 UTF-8 编码后上传");
        } catch (IOException e) {
            throw BusinessException.invalid("无法读取上传的文件");
        }
    }

    @DeleteMapping("/documents/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        permissions.requirePermission("knowledge:manage");
        service.delete(id);
        return ApiResponse.of(null);
    }

    @PostMapping("/versions/{id}/retry")
    public ApiResponse<Void> retry(@PathVariable Long id) {
        permissions.requirePermission("knowledge:manage");
        service.retry(id);
        return ApiResponse.of(null);
    }

    @PostMapping("/documents/{id}/versions")
    public ApiResponse<Map<String, Long>> createVersion(@PathVariable Long id,
                                                        @Valid @RequestBody CreateVersionRequest request) {
        CurrentUserView user = permissions.requirePermission("knowledge:manage");
        return ApiResponse.of(Map.of("id", service.createVersion(user.id(), id, request)));
    }

    @PostMapping("/versions/{id}/publish")
    public ApiResponse<Void> publish(@PathVariable Long id) {
        permissions.requirePermission("knowledge:manage");
        service.publish(id);
        return ApiResponse.of(null);
    }

    @PostMapping("/documents/{id}/unpublish")
    public ApiResponse<Void> unpublish(@PathVariable Long id) {
        permissions.requirePermission("knowledge:manage");
        service.unpublish(id);
        return ApiResponse.of(null);
    }

    private CurrentUserView requireReader() {
        return permissions.hasPermission("knowledge:manage")
                ? permissions.requirePermission("knowledge:manage")
                : permissions.requirePermission("knowledge:read");
    }
}
