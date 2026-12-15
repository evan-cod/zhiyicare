package com.hexiao.zhiyiyunhu.modules.audit.dto;

import com.hexiao.zhiyiyunhu.modules.audit.api.AuditApi.Metadata;

/** 审计 HTTP 查询与响应；响应只含 ID、受控元数据和追踪信息。 */
public final class AuditDtos {

    private AuditDtos() {
    }

    public record AuditEventQuery(String action, String objectType, Long objectId, String result,
                                  Long residentId, Long actorId, String from, String to,
                                  Long page, Long size) {
    }

    public record AuditEventView(String id, String actorId, String action, String objectType,
                                 String objectId, String residentId, String result, Metadata detail,
                                 String traceId, String createdAt) {
    }
}
