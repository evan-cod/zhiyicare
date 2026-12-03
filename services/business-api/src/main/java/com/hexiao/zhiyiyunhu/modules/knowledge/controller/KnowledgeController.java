package com.hexiao.zhiyiyunhu.modules.knowledge.controller;

import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.knowledge.application.KnowledgeService;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.CreateDocumentRequest;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.CreateVersionRequest;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.DocumentListItem;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.DocumentView;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/knowledge")
public class KnowledgeController {

    private final KnowledgeService service;
    private final PermissionChecker permissions;

    public KnowledgeController(KnowledgeService service, PermissionChecker permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @GetMapping("/documents")
    public ApiResponse<List<DocumentListItem>> list() {
        permissions.requirePermission("knowledge:read");
        return ApiResponse.of(service.list());
    }

    @GetMapping("/documents/{id}")
    public ApiResponse<DocumentView> get(@PathVariable Long id) {
        permissions.requirePermission("knowledge:read");
        return ApiResponse.of(service.get(id));
    }

    @PostMapping("/documents")
    public ApiResponse<Map<String, Long>> create(@Valid @RequestBody CreateDocumentRequest request) {
        CurrentUserView user = permissions.requirePermission("knowledge:manage");
        return ApiResponse.of(Map.of("id", service.createDocument(user.id(), request)));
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
}
