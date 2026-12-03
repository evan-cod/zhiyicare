package com.hexiao.zhiyiyunhu.platform.redis;

import java.time.Duration;
import java.util.Collections;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/**
 * 按老人维度的任务创建锁。
 * - 锁键带随机 owner token，释放时比较 token 后删除，避免误删他人锁。
 * - 有限租期，进程崩溃后自动过期；锁只是减少冲突的第一道闸门。
 * - 真正的防重复由 care_task.dedup_key 唯一约束承担，锁过期不会造成重复任务。
 */
@Component
public class ResidentTaskLock {

    private static final Duration TTL = Duration.ofSeconds(10);

    /** 仅当锁值为当前 owner 时才删除，防止超时后释放他人持有的锁。 */
    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('get', KEYS[1]) == ARGV[1] then
              return redis.call('del', KEYS[1])
            else
              return 0
            end
            """, Long.class);

    private final StringRedisTemplate redis;

    public ResidentTaskLock(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public static String key(Long residentId) {
        return "zyyh:lock:care-task:create:" + residentId;
    }

    /** 尝试在超时时间内获取锁，成功返回 owner token，失败返回 null。 */
    public String tryAcquire(Long residentId, Duration waitFor) {
        String key = key(residentId);
        String token = UUID.randomUUID().toString();
        long deadline = System.nanoTime() + waitFor.toNanos();
        do {
            Boolean ok = redis.opsForValue().setIfAbsent(key, token, TTL);
            if (Boolean.TRUE.equals(ok)) {
                return token;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        } while (System.nanoTime() < deadline);
        return null;
    }

    public void release(Long residentId, String token) {
        if (token == null) {
            return;
        }
        redis.execute(RELEASE_SCRIPT, Collections.singletonList(key(residentId)), token);
    }
}
