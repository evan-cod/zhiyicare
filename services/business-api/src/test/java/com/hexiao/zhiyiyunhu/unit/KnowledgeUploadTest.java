package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi;
import com.hexiao.zhiyiyunhu.modules.file.api.FileAccessApi.FileMeta;
import com.hexiao.zhiyiyunhu.modules.file.application.FileService;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.knowledge.application.KnowledgeService;
import com.hexiao.zhiyiyunhu.modules.knowledge.controller.KnowledgeController;
import com.hexiao.zhiyiyunhu.modules.knowledge.domain.KnowledgeVersion;
import com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.CreatedDocument;
import com.hexiao.zhiyiyunhu.modules.knowledge.infrastructure.KnowledgeDocumentMapper;
import com.hexiao.zhiyiyunhu.modules.knowledge.infrastructure.KnowledgeVersionMapper;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

class KnowledgeUploadTest {

    private static final CurrentUserView MANAGER = new CurrentUserView(7L, "manager", "知识管理员",
            List.of("ADMIN"), List.of("knowledge:manage"));

    @Test
    void markdownRegressionKeepsUtf8BomAndTextCreationRules() {
        KnowledgeService service = mock(KnowledgeService.class);
        PermissionChecker permissions = mock(PermissionChecker.class);
        when(permissions.requirePermission("knowledge:manage")).thenReturn(MANAGER);
        when(service.createWithText(eq(7L), any(), any())).thenReturn(new CreatedDocument(1L, 2L));
        byte[] bomText = "﻿# 合成护理规范\n正文".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile file = new MockMultipartFile("file", "护理.md", "text/markdown", bomText);

        new KnowledgeController(service, permissions).upload(file, "SOP");

        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(service).createWithText(eq(7L), any(), text.capture());
        assertThat(text.getValue()).isEqualTo("# 合成护理规范\n正文");
        verify(service, never()).createWithFile(any(), any(), any());
    }

    @Test
    void nulTextIsStillRejectedBeforeDocumentCreation() {
        KnowledgeService service = mock(KnowledgeService.class);
        PermissionChecker permissions = mock(PermissionChecker.class);
        when(permissions.requirePermission("knowledge:manage")).thenReturn(MANAGER);
        MockMultipartFile file = new MockMultipartFile("file", "bad.txt", "text/plain",
                new byte[]{'a', 0, 'b'});

        assertThatThrownBy(() -> new KnowledgeController(service, permissions).upload(file, "SOP"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("可读");
        verify(service, never()).createWithText(any(), any(), any());
    }

    @Test
    void binaryUploadStagesThenCreatesDocumentAndInitialVersion() {
        KnowledgeService service = mock(KnowledgeService.class);
        PermissionChecker permissions = mock(PermissionChecker.class);
        FileService files = mock(FileService.class);
        when(permissions.requirePermission("knowledge:manage")).thenReturn(MANAGER);
        when(files.stage(eq(7L), any(), eq("KNOWLEDGE_SOURCE"))).thenReturn(
                new FileMeta(30L, "sop.pdf", "application/pdf", 8, "a".repeat(64), "STAGED", 7L));
        when(service.createWithFile(eq(7L), any(), eq(30L))).thenReturn(new CreatedDocument(1L, 2L));
        MockMultipartFile file = new MockMultipartFile("file", "sop.pdf", "application/pdf",
                "%PDF-1.7".getBytes(StandardCharsets.UTF_8));

        CreatedDocument created = new KnowledgeController(service, permissions, files).upload(file, "SOP").data();

        assertThat(created).isEqualTo(new CreatedDocument(1L, 2L));
        verify(files).stage(7L, file, "KNOWLEDGE_SOURCE");
        verify(service).createWithFile(eq(7L), any(), eq(30L));
    }

    @Test
    void newFileVersionStoresDigestSnapshotAndAutoPublish() {
        KnowledgeDocumentMapper documents = mock(KnowledgeDocumentMapper.class);
        KnowledgeVersionMapper versions = mock(KnowledgeVersionMapper.class);
        FileAccessApi files = mock(FileAccessApi.class);
        when(files.find(30L)).thenReturn(Optional.of(
                new FileMeta(30L, "sop.pdf", "application/pdf", 8, "A".repeat(64), "STAGED", 7L)));
        when(documents.insert(any(com.hexiao.zhiyiyunhu.modules.knowledge.domain.KnowledgeDocument.class))).thenAnswer(invocation -> {
            com.hexiao.zhiyiyunhu.modules.knowledge.domain.KnowledgeDocument doc = invocation.getArgument(0);
            doc.setId(1L);
            return 1;
        });
        when(versions.insert(any(KnowledgeVersion.class))).thenAnswer(invocation -> {
            KnowledgeVersion version = invocation.getArgument(0);
            version.setId(2L);
            return 1;
        });
        KnowledgeService service = new KnowledgeService(documents, versions, files, Clock.systemUTC());

        service.createWithFile(7L, new com.hexiao.zhiyiyunhu.modules.knowledge.dto.KnowledgeDtos.CreateDocumentRequest(
                "合成文档", null, "SOP", null), 30L);

        ArgumentCaptor<KnowledgeVersion> version = ArgumentCaptor.forClass(KnowledgeVersion.class);
        verify(versions).insert(version.capture());
        assertThat(version.getValue().getFileSha256()).isEqualTo("a".repeat(64));
        assertThat(version.getValue().getFileId()).isEqualTo(30L);
        assertThat(version.getValue().getSourceText()).isNull();
        assertThat(version.getValue().getAutoPublish()).isTrue();
        verify(files).attach(7L, "KNOWLEDGE_SOURCE", "KNOWLEDGE", 1L, List.of(30L));
    }
}
