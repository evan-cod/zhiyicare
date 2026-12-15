package com.hexiao.zhiyiyunhu.modules.file.api;

/**
 * 短期文件授权凭证。实现只处理凭证编解码，不读取业务表或文件存储。
 */
public interface FileGrantApi {

    record FileGrantClaims(String aud, Long businessId, Long versionId, Long fileId, String sha256,
                           Integer attempt, String operationId, long iat, long exp, String jti) {
    }

    String issue(String audience, Long businessId, Long versionId, Long fileId, String sha256);

    /** 报告等一次性执行坐标还需要绑定 attempt 与幂等操作键。 */
    String issue(String audience, Long businessId, Long versionId, Long fileId, String sha256,
                 Integer attempt, String operationId);

    /** 验证签名、受众与有效期；任何失败都返回同一种授权异常。 */
    FileGrantClaims verify(String token, String expectedAudience);
}
