package com.hexiao.zhiyiyunhu.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hexiao.zhiyiyunhu.platform.redis.RateLimitProperties;
import com.hexiao.zhiyiyunhu.platform.redis.RateLimiter;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/** 显式配置 ZYHH_TEST_REDIS_HOST 后运行；只清理本测试合成 actor 的键。 */
class RateLimiterRedisIT {

    private static final Instant NOW = Instant.parse("2026-12-05T00:00:00Z");
    private LettuceConnectionFactory factory;
    private StringRedisTemplate redis;
    private long actorId;
    private RateLimiter limiter;

    @BeforeEach
    void setUp() {
        String host = System.getenv("ZYHH_TEST_REDIS_HOST");
        org.junit.jupiter.api.Assumptions.assumeTrue(host != null && !host.isBlank());
        RedisStandaloneConfiguration configuration = new RedisStandaloneConfiguration(
                host, Integer.parseInt(System.getenv().getOrDefault("ZYHH_TEST_REDIS_PORT", "6379")));
        String password = System.getenv("ZYHH_TEST_REDIS_PASSWORD");
        if (password != null && !password.isBlank()) {
            configuration.setPassword(password);
        }
        factory = new LettuceConnectionFactory(configuration);
        factory.afterPropertiesSet();
        factory.start();
        redis = new StringRedisTemplate(factory);
        actorId = System.nanoTime() & 0x7fffffff;
        limiter = limiterAt(NOW, 2);
    }

    @AfterEach
    void tearDown() {
        if (redis != null && factory.isRunning()) {
            Set<String> keys = redis.keys("zyyh:ratelimit:ai:*" + actorId + "*");
            if (keys != null && !keys.isEmpty()) {
                redis.delete(keys);
            }
        }
        if (factory != null) {
            factory.destroy();
        }
    }

    @Test
    void duplicateAndDeniedRequestsAreAtomicAcrossConcurrentCalls() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Boolean>> calls = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                calls.add(() -> allowed("same_request"));
            }
            List<Future<Boolean>> results = pool.invokeAll(calls);
            for (Future<Boolean> result : results) {
                assertThat(result.get()).isTrue();
            }
            String bucket = String.valueOf(NOW.getEpochSecond() / 60);
            String counter = "zyyh:ratelimit:ai:" + actorId + ":" + bucket;
            assertThat(redis.opsForValue().get(counter)).isEqualTo("1");

            assertThatCode(() -> limiter.checkAiQuestion(actorId, 42L, "second_request"))
                    .doesNotThrowAnyException();
            assertThatThrownBy(() -> limiter.checkAiQuestion(actorId, 42L, "over_limit"))
                    .isInstanceOfSatisfying(BusinessException.class, error -> {
                        assertThat(error.code()).isEqualTo(ErrorCode.RATE_LIMITED);
                        assertThat(error.details()).containsKey("retryAfterSeconds");
                    });
            assertThat(redis.opsForValue().get(counter)).isEqualTo("3");
            assertThatThrownBy(() -> limiter.checkAiQuestion(actorId, 42L, "over_limit"))
                    .isInstanceOf(BusinessException.class);
            assertThat(redis.opsForValue().get(counter)).isEqualTo("3");

            RateLimiter nextWindow = limiterAt(NOW.plusSeconds(61), 2);
            assertThatCode(() -> nextWindow.checkAiQuestion(actorId, 42L, "next_window_request"))
                    .doesNotThrowAnyException();
        } finally {
            pool.shutdown();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void deniedMarkerExpiresWithTheRealRedisWindow() throws Exception {
        RateLimiter shortWindow = new RateLimiter(redis, Clock.systemUTC(),
                new RateLimitProperties(true, 1, 1));
        Thread.sleep(1_100 - System.currentTimeMillis() % 1_000);
        shortWindow.checkAiQuestion(actorId, 42L, "first_short_window");
        assertThatThrownBy(() -> shortWindow.checkAiQuestion(actorId, 42L, "retry_short_window"))
                .isInstanceOf(BusinessException.class);

        Thread.sleep(1_100);

        assertThatCode(() -> shortWindow.checkAiQuestion(actorId, 42L, "retry_short_window"))
                .doesNotThrowAnyException();
    }

    @Test
    void stoppedRedisConnectionFailsClosed() {
        factory.stop();
        assertThatThrownBy(() -> limiter.checkAiQuestion(actorId, 42L, "outage"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
    }

    private RateLimiter limiterAt(Instant instant, int maxRequests) {
        return new RateLimiter(redis, Clock.fixed(instant, ZoneOffset.UTC),
                new RateLimitProperties(true, maxRequests, 60));
    }

    private boolean allowed(String requestId) {
        try {
            limiter.checkAiQuestion(actorId, 42L, requestId);
            return true;
        } catch (BusinessException error) {
            if (error.code() == ErrorCode.RATE_LIMITED) {
                return false;
            }
            throw error;
        }
    }
}
