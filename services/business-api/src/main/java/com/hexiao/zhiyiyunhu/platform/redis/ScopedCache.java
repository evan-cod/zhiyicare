package com.hexiao.zhiyiyunhu.platform.redis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 范围化缓存：键必须包含授权范围，避免不同角色复用彼此可见的统计。
 * Redis 不可用时直接回源，不让统计拖垮业务。
 */
@Component
public class ScopedCache {

    private static final Logger log = LoggerFactory.getLogger(ScopedCache.class);
    private static final Duration BASE_TTL = Duration.ofSeconds(45);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    public ScopedCache(StringRedisTemplate redis, ObjectMapper objectMapper) {
        this.redis = redis;
        this.objectMapper = objectMapper;
    }

    /** TTL 加 0–15 秒抖动，避免同批缓存同时过期造成回源尖峰。 */
    public <T> T get(String key, TypeReference<T> type, Supplier<T> loader) {
        try {
            String cached = redis.opsForValue().get(key);
            if (cached != null) {
                return objectMapper.readValue(cached, type);
            }
        } catch (Exception ex) {
            log.warn("缓存读取失败，回源 key={}", key);
        }
        T value = loader.get();
        try {
            Duration ttl = BASE_TTL.plusSeconds(ThreadLocalRandom.current().nextInt(16));
            redis.opsForValue().set(key, objectMapper.writeValueAsString(value), ttl);
        } catch (Exception ex) {
            log.warn("缓存写入失败 key={}", key);
        }
        return value;
    }

    /** 按前缀失效：统计相关业务提交后调用。 */
    public void evictPrefix(String prefix) {
        try {
            var keys = redis.keys(prefix + "*");
            if (keys != null && !keys.isEmpty()) {
                redis.delete(keys);
            }
        } catch (Exception ex) {
            log.warn("缓存失效失败 prefix={}", prefix);
        }
    }
}
