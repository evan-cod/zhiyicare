package com.hexiao.zhiyiyunhu.platform.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** AI 服务连接参数。密钥只在服务端配置。 */
@ConfigurationProperties(prefix = "zyyh.ai")
public record AiServiceProperties(String baseUrl, String serviceToken, int connectTimeoutMs, int readTimeoutMs) {

    public AiServiceProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            baseUrl = "http://127.0.0.1:8001";
        }
        if (connectTimeoutMs <= 0) {
            connectTimeoutMs = 5000;
        }
        if (readTimeoutMs <= 0) {
            readTimeoutMs = 120000;
        }
    }
}
