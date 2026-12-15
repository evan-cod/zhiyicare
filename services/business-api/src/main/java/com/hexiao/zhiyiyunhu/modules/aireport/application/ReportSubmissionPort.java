package com.hexiao.zhiyiyunhu.modules.aireport.application;

import java.util.List;

/**
 * 向 AI 服务提交分析任务的端口。
 * Java 只负责登记 outbox；实际投递由调度器完成，因此提交失败不会回滚业务写入。
 */
public interface ReportSubmissionPort {

    record FileDescriptor(Long fileId, String originalName, String contentType,
                          long sizeBytes, String sha256) {
    }

    record SubmissionPayload(Long reportId, int revision, int attempt, String idempotencyKey,
                             String manualText, List<FileDescriptor> files, String metricsJson) {
    }

    /** 返回 AI 服务受理的 jobId；失败抛出异常，由调用方记录重试。 */
    String submit(SubmissionPayload payload);
}
