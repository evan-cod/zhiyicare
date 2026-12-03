package com.hexiao.zhiyiyunhu.platform.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 业务与安全可配置项，避免把策略常量散落在代码里。 */
@ConfigurationProperties(prefix = "zyyh")
public record BusinessProperties(Session session, Seed seed) {

    public record Session(String cookieName, String sameSite, boolean secure) {
    }

    public record Seed(boolean enabled) {
    }
}
