package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.file.api.FileGrantApi.FileGrantClaims;
import com.hexiao.zhiyiyunhu.modules.file.application.FileGrantProperties;
import com.hexiao.zhiyiyunhu.modules.file.application.HmacFileGrantService;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FileGrantServiceTest {

    private MutableClock clock;
    private HmacFileGrantService grants;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-05T00:00:00Z"));
        FileGrantProperties properties = new FileGrantProperties();
        properties.setGrantSecret("synthetic-test-secret-not-for-production");
        properties.setGrantTtlSeconds(60);
        grants = new HmacFileGrantService(properties, clock, new ObjectMapper());
    }

    @Test
    void issuesAndVerifiesControlledClaims() {
        String sha = "a".repeat(64);
        String token = grants.issue("KNOWLEDGE", 8L, 12L, 30L, sha);

        FileGrantClaims claims = grants.verify(token, "KNOWLEDGE");

        assertThat(claims.aud()).isEqualTo("KNOWLEDGE");
        assertThat(claims.businessId()).isEqualTo(8L);
        assertThat(claims.versionId()).isEqualTo(12L);
        assertThat(claims.fileId()).isEqualTo(30L);
        assertThat(claims.sha256()).isEqualTo(sha);
        assertThat(claims.jti()).isNotBlank();
        assertThat(claims.exp() - claims.iat()).isEqualTo(60);
        assertThat(token).doesNotContain("http", "/");
    }

    @Test
    void rejectsTamperingAndWrongAudience() {
        String token = grants.issue("KNOWLEDGE", 8L, 12L, 30L, "b".repeat(64));
        String tampered = (token.charAt(0) == 'A' ? 'B' : 'A') + token.substring(1);

        assertThatThrownBy(() -> grants.verify(tampered, "KNOWLEDGE"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("无效或已过期");
        assertThatThrownBy(() -> grants.verify(token, "REPORT"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsExpiredAndNotYetIssuedTokens() {
        String token = grants.issue("KNOWLEDGE", 8L, 12L, 30L, "c".repeat(64));
        clock.setInstant(Instant.parse("2026-12-05T00:01:00Z"));
        assertThatThrownBy(() -> grants.verify(token, "KNOWLEDGE"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("已过期");

        clock.setInstant(Instant.parse("2026-12-05T00:00:00Z"));
        String futureToken = grants.issue("KNOWLEDGE", 8L, 12L, 30L, "c".repeat(64));
        clock.setInstant(Instant.parse("2026-12-04T23:59:59Z"));
        assertThatThrownBy(() -> grants.verify(futureToken, "KNOWLEDGE"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void reportGrantBindsAttemptAndIdempotencyKey() {
        String token = grants.issue("REPORT", 8L, 2L, 30L, "d".repeat(64),
                3, "report:8:r2:a3");

        FileGrantClaims claims = grants.verify(token, "REPORT");

        assertThat(claims.attempt()).isEqualTo(3);
        assertThat(claims.operationId()).isEqualTo("report:8:r2:a3");
        assertThat(claims.versionId()).isEqualTo(2L);
    }

    @Test
    void executionScopedGrantRequiresCompleteValidCoordinates() {
        assertThatThrownBy(() -> grants.issue("REPORT", 8L, 2L, 30L, "d".repeat(64),
                null, "report:8:r2:a3")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> grants.issue("REPORT", 8L, 2L, 30L, "d".repeat(64),
                3, null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> grants.issue("REPORT", 8L, 2L, 30L, "d".repeat(64),
                3, "contains spaces")).isInstanceOf(BusinessException.class);
    }

    @Test
    void missingOrShortSecretFailsClosedAtStartup() {
        FileGrantProperties missing = new FileGrantProperties();
        assertThatThrownBy(() -> new HmacFileGrantService(missing, clock, new ObjectMapper()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("至少 32 个字符");

        FileGrantProperties shortSecret = new FileGrantProperties();
        shortSecret.setGrantSecret("too-short");
        assertThatThrownBy(() -> new HmacFileGrantService(shortSecret, clock, new ObjectMapper()))
                .isInstanceOf(IllegalStateException.class);
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void setInstant(Instant instant) {
            this.instant = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
