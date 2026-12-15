package com.hexiao.zhiyiyunhu.modules.aireport.application;

import com.hexiao.zhiyiyunhu.modules.aireport.domain.AiReport;
import com.hexiao.zhiyiyunhu.modules.aireport.infrastructure.AiReportMapper;
import com.hexiao.zhiyiyunhu.modules.file.api.FileBusinessAccessHandler;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import org.springframework.stereotype.Component;

@Component
public class ReportFileAccessHandler implements FileBusinessAccessHandler {

    private final AiReportMapper reportMapper;
    private final ResidentAccessApi residentAccessApi;

    public ReportFileAccessHandler(AiReportMapper reportMapper, ResidentAccessApi residentAccessApi) {
        this.reportMapper = reportMapper;
        this.residentAccessApi = residentAccessApi;
    }

    @Override
    public String businessType() {
        return "REPORT";
    }

    @Override
    public void requireReadable(CurrentUserView actor, Long businessId) {
        if (!actor.hasPermission("report:read")) {
            throw BusinessException.forbidden("没有读取报告附件的权限");
        }
        AiReport report = reportMapper.selectById(businessId);
        if (report == null || !residentAccessApi.canAccess(
                actor.id(), actor.isSupervisor(), report.getResidentId())) {
            throw BusinessException.notFound("文件不存在或无权访问");
        }
    }
}
