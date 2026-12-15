# AI 服务：infrastructure/ocr

| 文件 | 职责 |
|---|---|
| `subprocess_parser.py` | 在独立临时目录调用 OCR worker，使用 `python -I` 隔离模块搜索路径，限制输入/输出并清理临时文件 |
| `worker.py` | 仅加载本地 RapidOCR 模型，对指定图片执行识别并返回受控 JSON 结果 |

调用进程为 worker 创建独立进程组；硬超时后终止整个进程组，避免模型推理悬挂或遗留子进程。可重试 worker 故障与确定性解析失败分开映射。OCR 只提供原文和识别置信度，不做医学判断，也不得补造缺失数值。
