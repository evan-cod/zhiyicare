package com.hexiao.zhiyiyunhu.modules.file.controller;

import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi.FileMeta;
import com.hexiao.zhiyiyunhu.modules.file.application.FileAccessAuthorization;
import com.hexiao.zhiyiyunhu.modules.file.application.FileService;
import com.hexiao.zhiyiyunhu.modules.file.domain.FileObject;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import jakarta.servlet.http.HttpServletResponse;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 私有附件下载；暂存件与业务附件共用同一读授权。 */
@RestController
@RequestMapping("/api/v1/files")
public class AuthorizedDownloadController {

    private final FileService fileService;
    private final FileAccessAuthorization accessAuthorization;
    private final PermissionChecker permissions;

    public AuthorizedDownloadController(FileService fileService, FileAccessAuthorization accessAuthorization,
                                        PermissionChecker permissions) {
        this.fileService = fileService;
        this.accessAuthorization = accessAuthorization;
        this.permissions = permissions;
    }

    @GetMapping("/{id}/content")
    public void content(@PathVariable Long id, HttpServletResponse response, java.util.Locale locale) {
        CurrentUserView actor = permissions.user();
        FileObject object = fileService.requireObject(id);
        accessAuthorization.requireReadable(actor, object);

        FileMeta meta = fileService.find(id).orElseThrow(() -> BusinessException.notFound("文件不存在"));
        response.setContentType(meta.contentType());
        response.setContentLengthLong(meta.sizeBytes());
        String encoded = URLEncoder.encode(meta.originalName(), StandardCharsets.UTF_8).replace("+", "%20");
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + encoded);
        response.setHeader("Cache-Control", "no-store, private");
        try (InputStream in = fileService.openStream(object)) {
            in.transferTo(response.getOutputStream());
        } catch (Exception e) {
            throw new IllegalStateException("文件读取失败", e);
        }
    }
}
