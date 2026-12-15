package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.hexiao.zhiyiyunhu.platform.redis.RateLimitProperties;
import com.hexiao.zhiyiyunhu.platform.redis.RateLimiter;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

class RateLimiterTest {

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-05T00:00:23Z"), ZoneOffset.UTC);

    @Test
    void allowsAcceptedAndDuplicateTransportRetry() {
        RateLimiter limiter = limiter(true);
        when(redis.execute(any(), anyList(), any(), any(), any())).thenReturn(List.of(1L, 0L));

        assertThatCode(() -> limiter.checkAiQuestion(1L, 2L, "request-1"))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsBeforeSseWithRetryAfter() {
        RateLimiter limiter = limiter(true);
        when(redis.execute(any(), anyList(), any(), any(), any())).thenReturn(List.of(0L, 37L));

        assertThatThrownBy(() -> limiter.checkAiQuestion(1L, 2L, "request-2"))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.code()).isEqualTo(ErrorCode.RATE_LIMITED);
                    assertThat(error.details()).containsEntry("retryAfterSeconds", 37L);
                });
    }

    @Test
    void disabledRateLimitDoesNotTouchRedis() {
        RateLimiter limiter = limiter(false);

        limiter.checkAiQuestion(1L, 2L, "request-3");

        verifyNoInteractions(redis);
    }

    @Test
    void redisFailureFailsClosedForAiOnly() {
        RateLimiter limiter = limiter(true);
        when(redis.execute(any(), anyList(), any(), any(), any())).thenThrow(new RuntimeException("synthetic outage"));

        assertThatThrownBy(() -> limiter.checkAiQuestion(1L, 2L, "request-4"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
    }

    private RateLimiter limiter(boolean enabled) {
        return new RateLimiter(redis, clock, new RateLimitProperties(enabled, 10, 60));
    }
}
