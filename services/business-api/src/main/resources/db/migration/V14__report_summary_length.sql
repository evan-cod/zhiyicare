-- Python ReportAnalysisModel 允许最多 5,000 字符；报告投影与完整结果使用同一摘要，不在 Java 静默截断。
ALTER TABLE ai_report
    MODIFY COLUMN summary VARCHAR(5000) NULL COMMENT '当前结果摘要，长度与 AI 报告契约一致';
