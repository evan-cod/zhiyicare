package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hexiao.zhiyiyunhu.modules.resident.application.ResidentAccessService;
import com.hexiao.zhiyiyunhu.modules.resident.infrastructure.ResidentAssignmentMapper;
import com.hexiao.zhiyiyunhu.modules.resident.infrastructure.ResidentMapper;
import java.lang.reflect.Method;
import java.util.List;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;

class ResidentAssignmentScopeTest {

    @Test
    void currentAssignmentQueriesExcludeFutureAndExpiredRows() throws Exception {
        for (String methodName : List.of("selectActiveResidentIds", "countActive")) {
            String sql = annotatedSql(methodName);
            assertThat(sql)
                    .contains("start_date <= DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR)")
                    .contains("end_date IS NULL OR end_date >= DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR)");
        }
    }

    @Test
    void duplicateCheckStillIncludesFutureActivePlans() throws Exception {
        assertThat(annotatedSql("countActiveStatus"))
                .contains("status = 'ACTIVE'")
                .doesNotContain("start_date <= DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR)");
    }

    @Test
    void accessServiceUsesTheSameCurrentScopeForListsAndSingleResidents() {
        ResidentAssignmentMapper mapper = mock(ResidentAssignmentMapper.class);
        ResidentAccessService service = new ResidentAccessService(mapper, mock(ResidentMapper.class));
        when(mapper.selectActiveResidentIds(7L)).thenReturn(List.of(41L));
        when(mapper.countActive(41L, 7L)).thenReturn(1);
        when(mapper.countActive(42L, 7L)).thenReturn(0);

        assertThat(service.scopedResidentIds(7L, false)).containsExactly(41L);
        assertThat(service.canAccess(7L, false, 41L)).isTrue();
        assertThat(service.canAccess(7L, false, 42L)).isFalse();
        assertThat(service.scopedResidentIds(7L, true)).isNull();
        assertThat(service.canAccess(7L, true, 42L)).isTrue();
    }

    private static String annotatedSql(String methodName) throws NoSuchMethodException {
        Method method = List.of(ResidentAssignmentMapper.class.getDeclaredMethods()).stream()
                .filter(candidate -> candidate.getName().equals(methodName))
                .findFirst().orElseThrow();
        return String.join(" ", method.getAnnotation(Select.class).value()).replaceAll("\\s+", " ");
    }
}
