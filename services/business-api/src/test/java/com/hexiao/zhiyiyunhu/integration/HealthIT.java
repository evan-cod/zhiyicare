package com.hexiao.zhiyiyunhu.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;

/**
 * 需要真实 MySQL 与 Redis 的集成测试。
 * 运行方式：DB_HOST/DB_PORT/REDIS_HOST 已配置且设置 RUN_INTEGRATION_TESTS=true。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class HealthIT {

    @Autowired
    private TestRestTemplate rest;

    @Test
    void healthEndpointIsUp() {
        ResponseEntity<String> response = rest.getForEntity("/actuator/health", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("\"status\":\"UP\"");
    }

    @Test
    void anonymousApiIsRejected() {
        ResponseEntity<String> response = rest.getForEntity("/api/v1/auth/me", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(401);
    }
}
