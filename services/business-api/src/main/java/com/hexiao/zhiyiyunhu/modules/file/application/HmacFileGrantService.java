package com.hexiao.zhiyiyunhu.modules.file.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.file.api.FileGrantApi;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

/** 受控 JSON claims + HMAC-SHA256；令牌不写入 URL 或日志。 */
@Service
public class HmacFileGrantService implements FileGrantApi {

    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();
    private static final Pattern SHA256 = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern OPERATION_ID = Pattern.compile("[A-Za-z0-9:_-]{1,128}");
    private static final int MAX_PAYLOAD_BYTES = 2048;

    private final FileGrantProperties properties;
    private final Clock clock;
    private final ObjectMapper objectMapper;

    public HmacFileGrantService(FileGrantProperties properties, Clock clock, ObjectMapper objectMapper) {
        if (properties.getGrantSecret() == null || properties.getGrantSecret().length() < 32) {
            throw new IllegalStateException("zyyh.file.grant-secret 必须显式配置且至少 32 个字符");
        }
        if (properties.getGrantTtlSeconds() <= 0) {
            throw new IllegalStateException("zyyh.file.grant-ttl-seconds 必须大于 0");
        }
        this.properties = properties;
        this.clock = clock;
        this.objectMapper = objectMapper;
    }

    @Override
    public String issue(String audience, Long businessId, Long versionId, Long fileId, String sha256) {
        return issue(audience, businessId, versionId, fileId, sha256, null, null);
    }

    @Override
    public String issue(String audience, Long businessId, Long versionId, Long fileId, String sha256,
                        Integer attempt, String operationId) {
        requireClaims(audience, businessId, versionId, fileId, sha256, attempt, operationId);
        long issuedAt = clock.instant().getEpochSecond();
        FileGrantClaims claims = new FileGrantClaims(audience, businessId, versionId, fileId,
                sha256.toLowerCase(Locale.ROOT), attempt, operationId, issuedAt,
                Math.addExact(issuedAt, properties.getGrantTtlSeconds()), UUID.randomUUID().toString());
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("aud", claims.aud());
            payload.put("businessId", claims.businessId());
            payload.put("versionId", claims.versionId());
            payload.put("fileId", claims.fileId());
            payload.put("sha256", claims.sha256());
            if (claims.attempt() != null) {
                payload.put("attempt", claims.attempt());
                payload.put("operationId", claims.operationId());
            }
            payload.put("iat", claims.iat());
            payload.put("exp", claims.exp());
            payload.put("jti", claims.jti());
            byte[] json = objectMapper.writeValueAsBytes(payload);
            String encodedPayload = ENCODER.encodeToString(json);
            String signature = ENCODER.encodeToString(sign(encodedPayload));
            return encodedPayload + "." + signature;
        } catch (Exception e) {
            throw new IllegalStateException("无法签发文件授权", e);
        }
    }

    @Override
    public FileGrantClaims verify(String token, String expectedAudience) {
        try {
            if (token == null || expectedAudience == null || expectedAudience.isBlank()) {
                throw invalidGrant();
            }
            String[] parts = token.split("\\.", -1);
            if (parts.length != 2 || parts[0].isEmpty() || parts[1].isEmpty()) {
                throw invalidGrant();
            }
            byte[] suppliedSignature = DECODER.decode(parts[1]);
            byte[] expectedSignature = sign(parts[0]);
            if (!MessageDigest.isEqual(expectedSignature, suppliedSignature)) {
                throw invalidGrant();
            }
            byte[] payload = DECODER.decode(parts[0]);
            if (payload.length == 0 || payload.length > MAX_PAYLOAD_BYTES) {
                throw invalidGrant();
            }
            FileGrantClaims claims = objectMapper.readValue(payload, FileGrantClaims.class);
            requireClaims(claims.aud(), claims.businessId(), claims.versionId(), claims.fileId(), claims.sha256(),
                    claims.attempt(), claims.operationId());
            if (claims.jti() == null || claims.jti().isBlank() || claims.jti().length() > 128
                    || !MessageDigest.isEqual(claims.aud().getBytes(StandardCharsets.UTF_8),
                    expectedAudience.getBytes(StandardCharsets.UTF_8))) {
                throw invalidGrant();
            }
            long now = clock.instant().getEpochSecond();
            if (claims.iat() > now || claims.exp() <= now || claims.exp() <= claims.iat()) {
                throw invalidGrant();
            }
            return claims;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw invalidGrant();
        }
    }

    private byte[] sign(String encodedPayload) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(properties.getGrantSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return mac.doFinal(encodedPayload.getBytes(StandardCharsets.US_ASCII));
    }

    private void requireClaims(String audience, Long businessId, Long versionId, Long fileId, String sha256,
                               Integer attempt, String operationId) {
        boolean executionScoped = attempt != null || operationId != null;
        if (audience == null || audience.isBlank() || audience.length() > 64
                || businessId == null || businessId <= 0 || versionId == null || versionId <= 0
                || fileId == null || fileId <= 0 || sha256 == null
                || !SHA256.matcher(sha256.toLowerCase(Locale.ROOT)).matches()
                || (executionScoped && (attempt == null || attempt <= 0 || operationId == null
                    || !OPERATION_ID.matcher(operationId).matches()))) {
            throw invalidGrant();
        }
    }

    private BusinessException invalidGrant() {
        return BusinessException.forbidden("文件授权无效或已过期");
    }
}
