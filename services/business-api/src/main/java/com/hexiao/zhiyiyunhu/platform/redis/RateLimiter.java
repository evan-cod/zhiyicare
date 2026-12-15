package com.hexiao.zhiyiyunhu.platform.redis;

import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/** AI 新逻辑提问限流；聊天请求的持久事实仍以 Mongo 为准。 */
@Component
public class RateLimiter {

    private static final String LUA = """
            local existing = redis.call('GET', KEYS[2])
            if existing then
              if existing == 'ALLOWED' then
                return {1, 0}
              end
              local remaining = tonumber(ARGV[3])
              return {0, remaining}
            end
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then
              redis.call('PEXPIRE', KEYS[1], tonumber(ARGV[2]) * 1000)
            end
            local remaining = tonumber(ARGV[3])
            if count > tonumber(ARGV[1]) then
              redis.call('SET', KEYS[2], 'DENIED', 'PX', remaining * 1000)
              return {0, remaining}
            end
            redis.call('SET', KEYS[2], 'ALLOWED')
            return {1, 0}
            """;

    private final StringRedisTemplate redis;
    private final Clock clock;
    private final RateLimitProperties properties;
    private final DefaultRedisScript<List> script = new DefaultRedisScript<>(LUA, List.class);

    public RateLimiter(StringRedisTemplate redis, Clock clock, RateLimitProperties properties) {
        this.redis = redis;
        this.clock = clock;
        this.properties = properties;
    }

    public void checkAiQuestion(Long actorId, Long conversationId, String clientRequestId) {
        if (!properties.enabled()) {
            return;
        }
        long now = clock.instant().getEpochSecond();
        long bucket = now / properties.windowSeconds();
        long remaining = Math.max(1, properties.windowSeconds() - now % properties.windowSeconds());
        String counterKey = "zyyh:ratelimit:ai:" + actorId + ":" + bucket;
        String requestKey = "zyyh:ratelimit:ai:request:" + actorId + ":" + conversationId + ":" + clientRequestId;
        List<?> result;
        try {
            result = redis.execute(script, List.of(counterKey, requestKey),
                    String.valueOf(properties.maxRequests()),
                    String.valueOf(remaining),
                    String.valueOf(remaining));
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "限流依赖暂不可用，请稍后重试");
        }
        if (result == null || result.size() != 2) {
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "限流依赖返回异常，请稍后重试");
        }
        if (((Number) result.get(0)).longValue() != 1) {
            long retryAfter = Math.max(1, ((Number) result.get(1)).longValue());
            throw new BusinessException(ErrorCode.RATE_LIMITED, "提问过于频繁，请稍后重试",
                    Map.of("retryAfterSeconds", retryAfter));
        }
    }
}
