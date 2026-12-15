package com.hexiao.zhiyiyunhu.platform.redis;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "zyyh.ai.rate-limit")
public record RateLimitProperties(boolean enabled, int maxRequests, int windowSeconds) {

    public RateLimitProperties {
        if (maxRequests <= 0) {
            maxRequests = 10;
        }
        if (windowSeconds <= 0) {
            windowSeconds = 60;
        }
    }
}
