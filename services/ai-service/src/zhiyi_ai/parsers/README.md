# AI 服务：parsers

已实现 `plain.py`（UTF-8 / GB18030 文本解码）和 `chunker.py`（按标题、段落与长度分块）。文件类型校验由 Java 上传入口负责。

下列为待实现文件，不代表已有代码。

| 计划文件 | 职责 |
|---|---|
| `pdf_parser.py` | 文本 PDF 与扫描页路由 |
| `image_parser.py` | 图片校验与 OCR 适配 |
| `manual_parser.py` | 文字/指标输入归一化 |
| `observation_normalizer.py` | 保留原始值、单位和来源 |
| `quality_gate.py` | 缺失、冲突、不清晰识别门槛 |
