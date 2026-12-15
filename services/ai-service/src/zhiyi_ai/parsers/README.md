# AI 服务：parsers

| 文件 | 职责 |
|---|---|
| `plain.py` / `chunker.py` | UTF-8 文本解码、按标题/段落/长度分块 |
| `models.py` | 文件描述符、解析文档、告警和带来源摘要的统一结果模型 |
| `pdf.py` | PyMuPDF 优先提取文本层，只把空文本或低文本页路由到 OCR |
| `docx.py` | DOCX 段落与表格文本提取 |
| `ocr.py` | 本地 RapidOCR 适配，解析图片和扫描页，区分可重试与确定性故障 |
| `document.py` | 按类型分派解析器，汇总页级/文档级完整性和告警 |
| `errors.py` | 解析与输入错误类型 |

Java 负责上传白名单和业务授权；Python 仍执行大小、编码、字符上限和实际内容检查。OCR 分数不是医学正确率，无法完整识别的来源必须返回告警或 NEEDS_INPUT，不能补造数值。知识 Markdown/TXT 只接受 UTF-8（可含 BOM），不再使用 GB18030 回退。
