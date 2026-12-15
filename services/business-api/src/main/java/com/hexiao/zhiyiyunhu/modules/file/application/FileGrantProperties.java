package com.hexiao.zhiyiyunhu.modules.file.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** zyyh.file.grant-secret / zyyh.file.grant-ttl-seconds。密钥必须由环境显式注入。 */
@ConfigurationProperties(prefix = "zyyh.file")
public class FileGrantProperties {

    private String grantSecret;
    private long grantTtlSeconds = 120;

    public String getGrantSecret() {
        return grantSecret;
    }

    public void setGrantSecret(String grantSecret) {
        this.grantSecret = grantSecret;
    }

    public long getGrantTtlSeconds() {
        return grantTtlSeconds;
    }

    public void setGrantTtlSeconds(long grantTtlSeconds) {
        this.grantTtlSeconds = grantTtlSeconds;
    }
}
