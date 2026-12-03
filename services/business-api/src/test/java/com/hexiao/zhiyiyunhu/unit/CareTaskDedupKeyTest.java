package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * dedup_key 规则：同一老人、同一项目、同一时间窗口必须得到相同键；
 * 任一维度变化必须得到不同键。它决定数据库唯一约束能否真正防重。
 */
class CareTaskDedupKeyTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 1, 8, 0);
    private static final LocalDateTime END = LocalDateTime.of(2026, 12, 1, 9, 0);

    private String dedupKey(Long residentId, Long careItemId, LocalDateTime start, LocalDateTime end)
            throws Exception {
        Class<?> clazz = Class.forName("com.hexiao.zhiyiyunhu.modules.caretask.application.CareTaskService");
        Method method = clazz.getDeclaredMethod("dedupKey", Long.class, Long.class, LocalDateTime.class, LocalDateTime.class);
        method.setAccessible(true);
        return (String) method.invoke(null, residentId, careItemId, start, end);
    }

    @Test
    @DisplayName("相同业务键生成相同摘要")
    void sameKeyProducesSameDigest() throws Exception {
        assertThat(dedupKey(1L, 10L, START, END)).isEqualTo(dedupKey(1L, 10L, START, END));
    }

    @Test
    @DisplayName("不同老人、项目或窗口生成不同摘要")
    void differentDimensionsProduceDifferentDigest() throws Exception {
        String base = dedupKey(1L, 10L, START, END);
        assertThat(dedupKey(2L, 10L, START, END)).isNotEqualTo(base);
        assertThat(dedupKey(1L, 11L, START, END)).isNotEqualTo(base);
        assertThat(dedupKey(1L, 10L, START.plusHours(1), END)).isNotEqualTo(base);
        assertThat(dedupKey(1L, 10L, START, END.plusHours(1))).isNotEqualTo(base);
    }

    @Test
    @DisplayName("摘要为 64 位十六进制，符合 CHAR(64) 列")
    void digestFormat() throws Exception {
        assertThat(dedupKey(1L, 10L, START, END)).matches("[0-9a-f]{64}");
    }
}
