# Python 测试：fixtures

- `synthetic-report.png`：完全合成的报告图片，用于本地图片 OCR 路径。
- `synthetic-scanned-report.pdf`：由合成图片生成的无文本层 PDF，用于扫描页路由、OCR、来源引用和质量门。

这些文件不包含真实老人、患者、机构报告或凭据，只用于自动化测试。它们不能用来声明中文表格识别率或医学正确率；新增 fixture 仍须使用合成/脱敏数据并记录生成方式。
