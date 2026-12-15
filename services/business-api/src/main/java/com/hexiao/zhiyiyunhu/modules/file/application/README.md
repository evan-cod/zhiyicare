# 私有文件与授权下载：应用用例

| 文件 | 职责 |
|---|---|
| `FileService.java` | STAGED 上传、owner/purpose/业务绑定、类型与大小限制、摘要登记、授权元数据和流式读取 |
| `FileAccessAuthorization.java` | 按业务类型分派公开附件读取权限，不把存储键暴露给其他模块 |
| `FileGrantProperties.java` | HMAC 密钥和短期有效期配置；密钥无公开默认值 |
| `HmacFileGrantService.java` | 受控 JSON claims、HMAC-SHA256、受众/有效期校验；报告授权额外绑定 attempt 与幂等键 |
| `PrivateFileStorage.java` | 私有卷读写、随机存储键、路径穿越防护和流式清理 |

通用裸 fileId 内部内容下载已移除。知识和报告分别通过不可变版本坐标签发 `X-File-Grant`；Python 只能按已授权坐标取源文件。
