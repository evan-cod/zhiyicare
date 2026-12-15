package com.hexiao.zhiyiyunhu.modules.file.controller;

import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi.FileMeta;
import com.hexiao.zhiyiyunhu.modules.file.application.FileAccessAuthorization;
import com.hexiao.zhiyiyunhu.modules.file.application.FileService;
import com.hexiao.zhiyiyunhu.modules.file.domain.FileObject;
import com.hexiao.zhiyiyunhu.modules.file.dto.FileDtos.UploadResponse;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/files")
public class FileController {

    private final FileService fileService;
    private final FileAccessAuthorization accessAuthorization;
    private final PermissionChecker permissions;

    public FileController(FileService fileService, FileAccessAuthorization accessAuthorization,
                          PermissionChecker permissions) {
        this.fileService = fileService;
        this.accessAuthorization = accessAuthorization;
        this.permissions = permissions;
    }

    /**
     * 暂存上传。文件此时不具备任何业务访问权，只有被报告/知识模块绑定后才可被相应角色读取。
     * 上传者需要具备报告创建或知识维护权限。
     */
    @PostMapping
    public ApiResponse<UploadResponse> upload(@RequestParam("file") MultipartFile file,
                                              @RequestParam(defaultValue = "REPORT_INPUT") String purpose) {
        CurrentUserView user = permissions.requireAnyRole("SUPERVISOR", "CAREGIVER", "ADMIN");
        String effectivePurpose = purpose == null || purpose.isBlank() ? "REPORT_INPUT" : purpose;
        String requiredPermission = "KNOWLEDGE_SOURCE".equals(effectivePurpose) ? "knowledge:manage" : "report:create";
        if (!user.hasPermission(requiredPermission)) {
            throw BusinessException.forbidden("没有上传该用途文件的权限");
        }
        FileMeta meta = fileService.stage(user.id(), file, effectivePurpose);
        return ApiResponse.of(new UploadResponse(meta.id(), meta.originalName(), meta.contentType(),
                meta.sizeBytes(), meta.sha256(), meta.status()));
    }

    @GetMapping("/{id}/metadata")
    public ApiResponse<FileMeta> metadata(@PathVariable Long id) {
        CurrentUserView user = permissions.user();
        FileObject object = fileService.requireObject(id);
        accessAuthorization.requireReadable(user, object);
        FileMeta meta = fileService.find(id).orElseThrow(() -> BusinessException.notFound("文件不存在"));
        return ApiResponse.of(meta);
    }
}
