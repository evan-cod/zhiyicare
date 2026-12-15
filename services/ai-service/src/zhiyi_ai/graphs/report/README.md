# 报告分析

`analyze.py` 的 `analyze_context` 接收已通过来源检查的完整上下文，调用模型后校验结束原因、JSON 结构和指标原文。作业执行、重试和投递由 `application/report_jobs.py` 与 `callbacks/java_callbacks.py` 负责。
