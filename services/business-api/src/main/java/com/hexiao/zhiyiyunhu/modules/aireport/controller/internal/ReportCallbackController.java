package com.hexiao.zhiyiyunhu.modules.aireport.controller.internal;

import com.hexiao.zhiyiyunhu.modules.aireport.application.ReportCallbackService;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportCallbackDtos.AnalysisCallback;
import com.hexiao.zhiyiyunhu.modules.aireport.dto.ReportCallbackDtos.CallbackAck;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部回调入口（Python → Java）。
 * 生产环境必须只在内网暴露并校验服务签名；当前为本地联调版本。
 * 重复事件返回 200 + outcome=IGNORED_DUPLICATE，避免 AI 侧无限重试。
 */
@RestController
@RequestMapping("/internal/v1/ai")
public class ReportCallbackController {

    private final ReportCallbackService service;

    public ReportCallbackController(ReportCallbackService service) {
        this.service = service;
    }

    @PostMapping("/report-events")
    public ApiResponse<CallbackAck> reportEvent(@Valid @RequestBody AnalysisCallback callback) {
        return ApiResponse.of(service.handle(callback));
    }
}
