package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi;
import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi.FileMeta;
import com.hexiao.zhiyiyunhu.modules.file.application.FileGrantProperties;
import com.hexiao.zhiyiyunhu.modules.file.application.HmacFileGrantService;
import com.hexiao.zhiyiyunhu.modules.knowledge.application.KnowledgeFileAccessService;
import com.hexiao.zhiyiyunhu.modules.knowledge.application.KnowledgeService;
import com.hexiao.zhiyiyunhu.modules.knowledge.controller.internal.KnowledgeInternalController;
import com.hexiao.zhiyiyunhu.modules.knowledge.domain.KnowledgeDocument;
import com.hexiao.zhiyiyunhu.modules.knowledge.domain.KnowledgeVersion;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

class KnowledgeFileAccessServiceTest {

    private KnowledgeService knowledge;
    private FileAccessApi files;
    private KnowledgeFileAccessService access;
    private KnowledgeVersion first;
    private KnowledgeVersion second;
    private String sha;
    private byte[] content;

    @BeforeEach
    void setUp() throws Exception {
        knowledge = mock(KnowledgeService.class);
        files = mock(FileAccessApi.class);
        content = "合成 PDF 原件字节".getBytes(StandardCharsets.UTF_8);
        sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        first = version(10L, 1, 30L, sha);
        second = version(11L, 2, 30L, sha);
        KnowledgeDocument document = new KnowledgeDocument();
        document.setId(20L);
        document.setTitle("合成护理规范");
        when(knowledge.requireVersion(anyLong())).thenAnswer(invocation -> {
            Long id = invocation.getArgument(0);
            if (id.equals(10L)) return first;
            if (id.equals(11L)) return second;
            throw BusinessException.notFound("版本已删除");
        });
        when(knowledge.requireDocument(20L)).thenReturn(document);
        when(files.find(30L)).thenReturn(java.util.Optional.of(
                new FileMeta(30L, "sop.pdf", "application/pdf", content.length, sha, "ATTACHED", 7L)));
        when(files.isAttachedTo(30L, "KNOWLEDGE", 20L)).thenReturn(true);
        when(files.openStream(30L)).thenAnswer(invocation -> new ByteArrayInputStream(content));
        FileGrantProperties properties = new FileGrantProperties();
        properties.setGrantSecret("synthetic-knowledge-file-test-secret");
        properties.setGrantTtlSeconds(120);
        HmacFileGrantService grants = new HmacFileGrantService(properties,
                Clock.fixed(Instant.parse("2026-12-05T00:00:00Z"), ZoneOffset.UTC), new ObjectMapper());
        access = new KnowledgeFileAccessService(knowledge, files, grants);
    }

    @Test
    void sourceContainsImmutableDescriptor() {
        Map<String, Object> source = new KnowledgeInternalController(knowledge, access).source(10L).data();

        assertThat(source).containsEntry("hasFile", true)
                .containsEntry("originalName", "sop.pdf")
                .containsEntry("contentType", "application/pdf")
                .containsEntry("sizeBytes", (long) content.length)
                .containsEntry("sha256", sha);
        assertThat(source).doesNotContainKeys("storageKey", "grant", "jobGrant");
    }

    @Test
    void grantDownloadsExactBytesAndShaHeader() throws Exception {
        String grant = access.issueGrant(10L);
        MockHttpServletResponse response = new MockHttpServletResponse();

        new KnowledgeInternalController(knowledge, access).fileContent(10L, grant, response);

        assertThat(response.getContentAsByteArray()).isEqualTo(content);
        assertThat(response.getHeader("X-File-Sha256")).isEqualTo(sha);
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    void grantCannotBeUsedAcrossVersionsOrAfterAttachmentChanges() {
        String grant = access.issueGrant(10L);

        assertThatThrownBy(() -> access.openInternal(11L, grant))
                .isInstanceOf(BusinessException.class).hasMessageContaining("不匹配");
        when(files.isAttachedTo(30L, "KNOWLEDGE", 20L)).thenReturn(false);
        assertThatThrownBy(() -> access.openInternal(10L, grant))
                .isInstanceOf(BusinessException.class).hasMessageContaining("绑定已失效");
    }

    @Test
    void legacyMissingDigestIsVisibleButCannotBeGranted() {
        first.setFileSha256(null);

        assertThat(access.source(10L).sha256()).isNull();
        assertThatThrownBy(() -> access.issueGrant(10L))
                .isInstanceOf(BusinessException.class).hasMessageContaining("缺少文件摘要");
    }

    @Test
    void changedFileDigestInvalidatesSourceAndGrant() {
        first.setFileSha256("0".repeat(64));

        assertThatThrownBy(() -> access.source(10L))
                .isInstanceOf(BusinessException.class).hasMessageContaining("摘要与不可变版本");
        assertThatThrownBy(() -> access.issueGrant(10L))
                .isInstanceOf(BusinessException.class);
    }

    private KnowledgeVersion version(Long id, int number, Long fileId, String fileSha) {
        KnowledgeVersion version = new KnowledgeVersion();
        version.setId(id);
        version.setDocumentId(20L);
        version.setVersionNo(number);
        version.setFileId(fileId);
        version.setFileSha256(fileSha);
        return version;
    }
}
