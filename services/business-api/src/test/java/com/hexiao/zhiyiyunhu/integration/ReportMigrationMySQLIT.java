package com.hexiao.zhiyiyunhu.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

/** 仅在显式提供独立合成 MySQL URL 时运行；不得指向任何真实业务库。 */
class ReportMigrationMySQLIT {

    @Test
    void currentSchemaStoresExtendedJsonLongSummaryAndSeparateRevisions() throws Exception {
        String url = System.getenv("ZYHH_TEST_MYSQL_URL");
        org.junit.jupiter.api.Assumptions.assumeTrue(url != null && !url.isBlank());
        String user = System.getenv().getOrDefault("ZYHH_TEST_MYSQL_USER", "root");
        String password = System.getenv().getOrDefault("ZYHH_TEST_MYSQL_PASSWORD", "");
        Flyway.configure().dataSource(url, user, password)
                .locations("filesystem:src/main/resources/db/migration")
                .load().migrate();

        try (Connection connection = DriverManager.getConnection(url, user, password)) {
            assertThat(singleLong(connection, """
                    SELECT CHARACTER_MAXIMUM_LENGTH FROM INFORMATION_SCHEMA.COLUMNS
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_report' AND COLUMN_NAME = 'summary'
                    """)).isEqualTo(5000L);

            long residentId;
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO resident(resident_no, name, gender) VALUES (?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                insert.setString(1, "SYNTHETIC-IT");
                insert.setString(2, "合成测试对象");
                insert.setString(3, "OTHER");
                insert.executeUpdate();
                try (ResultSet keys = insert.getGeneratedKeys()) {
                    keys.next();
                    residentId = keys.getLong(1);
                }
            }
            String summary = "摘".repeat(5000);
            long reportId;
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO ai_report(resident_id, title, current_revision, execution_status, "
                            + "current_attempt, summary, created_by) VALUES (?, ?, 2, 'RUNNING', 1, ?, 1)",
                    Statement.RETURN_GENERATED_KEYS)) {
                insert.setLong(1, residentId);
                insert.setString(2, "合成报告");
                insert.setString(3, summary);
                insert.executeUpdate();
                try (ResultSet keys = insert.getGeneratedKeys()) {
                    keys.next();
                    reportId = keys.getLong(1);
                }
            }
            insertResult(connection, reportId, 1, "a".repeat(64));
            insertResult(connection, reportId, 2, "b".repeat(64));

            assertThat(singleLong(connection, "SELECT COUNT(*) FROM ai_report_result WHERE report_id = " + reportId))
                    .isEqualTo(2L);
            assertThat(singleLong(connection, "SELECT CHAR_LENGTH(summary) FROM ai_report WHERE id = " + reportId))
                    .isEqualTo(5000L);
            try (PreparedStatement query = connection.prepareStatement("""
                    SELECT warnings_json, source_references_json, model_metadata_json
                    FROM ai_report_result WHERE report_id = ? AND input_revision = 2
                    """)) {
                query.setLong(1, reportId);
                try (ResultSet row = query.executeQuery()) {
                    assertThat(row.next()).isTrue();
                    assertThat(row.getString("warnings_json")).contains("SYNTHETIC_WARNING");
                    assertThat(row.getString("source_references_json")).contains("COMPLETE");
                    assertThat(row.getString("model_metadata_json")).contains("synthetic-model");
                }
            }
        }
    }

    private void insertResult(Connection connection, long reportId, int revision, String digest) throws Exception {
        try (PreparedStatement insert = connection.prepareStatement("""
                INSERT INTO ai_report_result(report_id, input_revision, attempt, result_version, summary,
                    abnormal_items, needs_input, warnings_json, source_references_json,
                    model_metadata_json, result_digest)
                VALUES (?, ?, 1, 1, '合成结果', '[]', '[]', ?, ?, ?, ?)
                """)) {
            insert.setLong(1, reportId);
            insert.setInt(2, revision);
            insert.setString(3, "[{\"code\":\"SYNTHETIC_WARNING\"}]");
            insert.setString(4, "[{\"fileId\":30,\"status\":\"COMPLETE\"}]");
            insert.setString(5, "{\"model\":\"synthetic-model\"}");
            insert.setString(6, digest);
            insert.executeUpdate();
        }
    }

    private long singleLong(Connection connection, String sql) throws Exception {
        try (Statement statement = connection.createStatement(); ResultSet row = statement.executeQuery(sql)) {
            assertThat(row.next()).isTrue();
            return row.getLong(1);
        }
    }
}
