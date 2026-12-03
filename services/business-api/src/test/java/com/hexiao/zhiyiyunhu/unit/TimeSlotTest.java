package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hexiao.zhiyiyunhu.modules.careplan.application.CarePlanService;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.lang.reflect.Method;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 执行时间段规范化：去重、排序、统一分隔符，非法格式拒绝。 */
class TimeSlotTest {

    private String normalize(String raw) throws Exception {
        Method method = CarePlanService.class.getDeclaredMethod("normalizeSlots", String.class);
        method.setAccessible(true);
        try {
            return (String) method.invoke(null, raw);
        } catch (java.lang.reflect.InvocationTargetException e) {
            // 反射调用会把业务异常包一层，拆出原始异常再断言
            if (e.getCause() instanceof Exception cause) throw cause;
            throw e;
        }
    }

    @Test
    @DisplayName("中文逗号、空格、重复项被规范")
    void normalizes() throws Exception {
        assertThat(normalize("19:00, 07:00，19:00")).isEqualTo("07:00,19:00");
        assertThat(normalize("14:00 08:00")).isEqualTo("08:00,14:00");
    }

    @Test
    @DisplayName("非 HH:mm 格式拒绝")
    void rejectsInvalid() {
        assertThatThrownBy(() -> normalize("9点")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> normalize("25:00")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> normalize(" , ")).isInstanceOf(BusinessException.class);
    }
}
