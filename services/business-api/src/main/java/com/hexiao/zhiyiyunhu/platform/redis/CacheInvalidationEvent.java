package com.hexiao.zhiyiyunhu.platform.redis;

import org.springframework.context.ApplicationEvent;

/** 业务事务提交后发布，用于失效首页统计缓存。 */
public class CacheInvalidationEvent extends ApplicationEvent {

    public CacheInvalidationEvent(Object source) {
        super(source);
    }
}
