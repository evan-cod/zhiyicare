package com.hexiao.zhiyiyunhu.modules.file.controller.internal;

import com.hexiao.zhiyiyunhu.modules.file.application.FileService;
import com.hexiao.zhiyiyunhu.modules.file.domain.FileObject;
import jakarta.servlet.http.HttpServletResponse;
import java.io.InputStream;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部取源文件（Python 分析/导入用）。
 * 不接受任意 URL，只按 fileId 读私有卷；生产需服务身份校验。
 */
@RestController
@RequestMapping("/internal/v1/ai/files")
public class FileInternalController {

    private final FileService fileService;

    public FileInternalController(FileService fileService) {
        this.fileService = fileService;
    }

    @GetMapping("/{id}/content")
    public void content(@PathVariable Long id, HttpServletResponse response) {
        FileObject object = fileService.requireObject(id);
        response.setContentType(object.getContentType());
        response.setContentLengthLong(object.getSizeBytes() == null ? 0 : object.getSizeBytes());
        try (InputStream in = fileService.openStream(object)) {
            in.transferTo(response.getOutputStream());
        } catch (Exception e) {
            throw new IllegalStateException("文件读取失败", e);
        }
    }
}
