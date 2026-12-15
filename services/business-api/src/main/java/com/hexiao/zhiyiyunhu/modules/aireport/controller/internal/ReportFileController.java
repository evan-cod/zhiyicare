package com.hexiao.zhiyiyunhu.modules.aireport.controller.internal;

import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportFileAccessService;
import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportFileAccessService.ReportFileContent;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.io.InputStream;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Python 按不可变报告坐标即时申请授权并读取单个附件。 */
@RestController
@RequestMapping("/internal/v1/ai/reports/{reportId}/input-revisions/{revision}/files/{fileId}")
public class ReportFileController {

    private final ReportFileAccessService files;

    public ReportFileController(ReportFileAccessService files) {
        this.files = files;
    }

    @PostMapping("/grant")
    public ApiResponse<Map<String, String>> grant(@PathVariable Long reportId,
                                                  @PathVariable Integer revision,
                                                  @PathVariable Long fileId,
                                                  @Valid @RequestBody GrantRequest request) {
        return ApiResponse.of(Map.of("grant", files.issueGrant(
                reportId, revision, fileId, request.attempt(), request.idempotencyKey())));
    }

    @GetMapping("/content")
    public void content(@PathVariable Long reportId,
                        @PathVariable Integer revision,
                        @PathVariable Long fileId,
                        @RequestHeader(ReportFileAccessService.GRANT_HEADER) String grant,
                        HttpServletResponse response) {
        ReportFileContent file = files.openInternal(reportId, revision, fileId, grant);
        response.setContentType(file.file().contentType());
        response.setContentLengthLong(file.file().sizeBytes());
        response.setHeader("X-File-Sha256", file.sha256());
        response.setHeader("Cache-Control", "no-store");
        try (InputStream in = file.content()) {
            in.transferTo(response.getOutputStream());
        } catch (Exception e) {
            throw new IllegalStateException("报告附件读取失败", e);
        }
    }

    public record GrantRequest(@NotNull @Positive Integer attempt,
                               @NotBlank @Pattern(regexp = "[A-Za-z0-9:_-]{1,128}") String idempotencyKey) {
    }
}
