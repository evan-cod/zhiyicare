package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.hexiao.zhiyiyunhu.modules.knowledge.application.KnowledgeService;
import com.hexiao.zhiyiyunhu.modules.knowledge.controller.KnowledgeController;
import com.hexiao.zhiyiyunhu.modules.knowledge.domain.KnowledgeDocument;
import com.hexiao.zhiyiyunhu.modules.knowledge.domain.KnowledgeVersion;
import com.hexiao.zhiyiyunhu.modules.knowledge.infrastructure.KnowledgeDocumentMapper;
import com.hexiao.zhiyiyunhu.modules.knowledge.infrastructure.KnowledgeVersionMapper;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class KnowledgeContentTest {
    KnowledgeDocumentMapper docs = mock(KnowledgeDocumentMapper.class);
    KnowledgeVersionMapper versions = mock(KnowledgeVersionMapper.class);
    KnowledgeService service = new KnowledgeService(docs, versions, null, Clock.systemUTC());
    KnowledgeDocument doc = new KnowledgeDocument();
    KnowledgeVersion version = new KnowledgeVersion();

    @BeforeEach void setup() {
        doc.setId(1L); doc.setTitle("护理文档"); doc.setStatus("PUBLISHED"); doc.setActiveVersionId(2L);
        version.setId(2L); version.setDocumentId(1L); version.setVersionNo(2);
        version.setIngestStatus("READY"); version.setPublishStatus("PUBLISHED"); version.setSourceText("## 正文\n完整内容");
        when(docs.selectById(1L)).thenReturn(doc);
        when(versions.selectById(2L)).thenReturn(version);
    }

    @Test void readerGetsCurrentPublishedText() {
        assertThat(service.content(2L, false).sourceText()).isEqualTo("## 正文\n完整内容");
    }

    @Test void readerCannotReadDraftRetiredOrNonActiveVersion() {
        for (String status : new String[]{"UNPUBLISHED", "RETIRED"}) {
            version.setPublishStatus(status);
            assertThatThrownBy(() -> service.content(2L, false)).isInstanceOfSatisfying(BusinessException.class,
                    e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
        }
        version.setPublishStatus("PUBLISHED"); doc.setActiveVersionId(3L);
        assertThatThrownBy(() -> service.content(2L, false)).isInstanceOf(BusinessException.class);
        doc.setActiveVersionId(2L); doc.setStatus("UNPUBLISHED");
        assertThatThrownBy(() -> service.content(2L, false)).isInstanceOf(BusinessException.class);
    }

    @Test void managerCanPreviewDraftAndFileHasExplicitEmptyText() {
        version.setPublishStatus("UNPUBLISHED");
        assertThat(service.content(2L, true).sourceText()).contains("完整内容");
        version.setSourceText(null); version.setFileId(9L);
        assertThat(service.content(2L, true).hasFile()).isTrue();
        assertThat(service.content(2L, true).sourceText()).isNull();
    }

    @Test void missingVersionReturnsNotFound() {
        assertThatThrownBy(() -> service.content(999L, true)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test void controllerRequiresReadPermissionBeforeAccessingContent() {
        PermissionChecker permission = mock(PermissionChecker.class);
        KnowledgeService unused = mock(KnowledgeService.class);
        when(permission.requirePermission("knowledge:read")).thenThrow(BusinessException.forbidden("无权限"));
        assertThatThrownBy(() -> new KnowledgeController(unused, permission).content(2L)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(unused);
    }

    @Test void genericFileAuthorizationRejectsHistoricalFileForReaderButAllowsManager() {
        version.setFileId(9L);
        CurrentUserView reader = new CurrentUserView(3L, "reader", "读者", List.of("SUPERVISOR"), List.of("knowledge:read"));
        CurrentUserView manager = new CurrentUserView(4L, "manager", "管理者", List.of("ADMIN"), List.of("knowledge:manage"));

        service.requireFileReadable(reader, 1L, 9L);
        assertThatThrownBy(() -> service.requireFileReadable(reader, 1L, 8L))
                .isInstanceOf(BusinessException.class);
        service.requireFileReadable(manager, 1L, 8L);

        doc.setStatus("UNPUBLISHED");
        assertThatThrownBy(() -> service.requireFileReadable(reader, 1L, 9L))
                .isInstanceOf(BusinessException.class);
        service.requireFileReadable(manager, 1L, 8L);
    }
}
