package com.hexiao.zhiyiyunhu.modules.knowledge.controller;

import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.knowledge.application.KnowledgeFileAccessService;
import com.hexiao.zhiyiyunhu.modules.knowledge.application.KnowledgeFileAccessService.KnowledgeFileContent;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import jakarta.servlet.http.HttpServletResponse;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 浏览器按知识版本下载原件，避免通用 fileId 端点绕过版本发布状态。 */
@RestController
@RequestMapping("/api/v1/knowledge")
public class KnowledgeFileController {

    private final KnowledgeFileAccessService files;
    private final PermissionChecker permissions;

    public KnowledgeFileController(KnowledgeFileAccessService files, PermissionChecker permissions) {
        this.files = files;
        this.permissions = permissions;
    }

    @GetMapping("/versions/{id}/file/content")
    public void content(@PathVariable Long id, HttpServletResponse response) {
        CurrentUserView actor = permissions.hasPermission("knowledge:manage")
                ? permissions.requirePermission("knowledge:manage")
                : permissions.requirePermission("knowledge:read");
        KnowledgeFileContent file = files.openForActor(id, actor);
        response.setContentType(file.file().contentType());
        response.setContentLengthLong(file.file().sizeBytes());
        response.setHeader("X-File-Sha256", file.sha256());
        response.setHeader("Cache-Control", "no-store, private");
        String encoded = URLEncoder.encode(file.file().originalName(), StandardCharsets.UTF_8).replace("+", "%20");
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + encoded);
        try (InputStream in = file.content()) {
            in.transferTo(response.getOutputStream());
        } catch (Exception e) {
            throw new IllegalStateException("知识文件读取失败", e);
        }
    }
}
