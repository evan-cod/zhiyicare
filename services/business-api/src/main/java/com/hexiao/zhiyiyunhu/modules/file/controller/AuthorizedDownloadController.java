package com.hexiao.zhiyiyunhu.modules.file.controller;

import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.AiReportMapper;
import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi.FileMeta;
import com.hexiao.zhiyiyunhu.modules.file.application.FileService;
import com.hexiao.zhiyiyunhu.modules.file.domain.FileObject;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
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

/**
 * 文件内容下载。
 * 路径不在 nginx 公开目录，必须经本接口；授权依据是文件所属业务对象的老人范围：
 * - 主管：本机构全部报告的文件
 * - 护理员：只能下载分配给自己的老人的报告文件
 * - 管理员：没有报告查看权限，一律拒绝
 * 未绑定到任何业务对象的暂存文件，只有上传者本人能下载。
 */
@RestController
@RequestMapping("/api/v1/files")
public class AuthorizedDownloadController {

    private final FileService fileService;
    private final AiReportMapper reportMapper;
    private final ResidentAccessApi residentAccessApi;
    private final PermissionChecker permissions;

    public AuthorizedDownloadController(FileService fileService, AiReportMapper reportMapper,
                                        ResidentAccessApi residentAccessApi, PermissionChecker permissions) {
        this.fileService = fileService;
        this.reportMapper = reportMapper;
        this.residentAccessApi = residentAccessApi;
        this.permissions = permissions;
    }

    @GetMapping("/{id}/content")
    public void content(@PathVariable Long id, HttpServletResponse response, java.util.Locale locale) {
        CurrentUserView actor = permissions.user();
        FileObject object = fileService.requireObject(id);
        authorize(actor, object);

        FileMeta meta = fileService.find(id).orElseThrow(() -> BusinessException.notFound("文件不存在"));
        response.setContentType(meta.contentType());
        response.setContentLengthLong(meta.sizeBytes());
        String encoded = URLEncoder.encode(meta.originalName(), StandardCharsets.UTF_8).replace("+", "%20");
        response.setHeader("Content-Disposition",
                "attachment; filename*=UTF-8''" + encoded);
        // 私有内容禁止浏览器缓存，避免共享设备泄露
        response.setHeader("Cache-Control", "no-store, private");
        try (InputStream in = fileService.openStream(object)) {
            in.transferTo(response.getOutputStream());
        } catch (Exception e) {
            throw new IllegalStateException("文件读取失败", e);
        }
    }

    private void authorize(CurrentUserView actor, FileObject object) {
        if (!"REPORT".equals(object.getBusinessType()) || object.getBusinessId() == null) {
            // 尚未绑定业务对象：只有上传者本人可取
            if (!object.getOwnerUserId().equals(actor.id())) {
                throw BusinessException.notFound("文件不存在或无权访问");
            }
            return;
        }
        if (!actor.hasPermission("report:read")) {
            throw BusinessException.forbidden("没有下载报告附件的权限");
        }
        AiReport report = reportMapper.selectById(object.getBusinessId());
        if (report == null
                || !residentAccessApi.canAccess(actor.id(), actor.isSupervisor(), report.getResidentId())) {
            throw BusinessException.notFound("文件不存在或无权访问");
        }
    }
}
