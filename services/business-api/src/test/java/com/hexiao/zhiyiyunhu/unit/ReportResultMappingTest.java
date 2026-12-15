package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.hexiao.zhiyiyunhu.modules.aireport.domain.ReportResult;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;

class ReportResultMappingTest {

    @Test
    void extendedResultFieldsMapToActualV11Columns() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "result-mapping");
        TableInfo table = TableInfoHelper.initTableInfo(assistant, ReportResult.class);

        Set<String> columns = table.getFieldList().stream().map(field -> field.getColumn())
                .collect(Collectors.toSet());
        assertThat(columns).contains("warnings_json", "source_references_json", "model_metadata_json");
        assertThat(columns).doesNotContain("warnings", "source_references", "model_metadata");
    }

    @Test
    void explicitColumnsStayStableIfJavaPropertyNamesChange() throws Exception {
        assertThat(ReportResult.class.getDeclaredField("warnings")
                .getAnnotation(TableField.class).value()).isEqualTo("warnings_json");
        assertThat(ReportResult.class.getDeclaredField("sourceReferences")
                .getAnnotation(TableField.class).value()).isEqualTo("source_references_json");
        assertThat(ReportResult.class.getDeclaredField("modelMetadata")
                .getAnnotation(TableField.class).value()).isEqualTo("model_metadata_json");
    }
}
