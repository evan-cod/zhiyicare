package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hexiao.zhiyiyunhu.modules.file.api.FileBusinessAccessHandler;
import com.hexiao.zhiyiyunhu.modules.file.application.FileAccessAuthorization;
import com.hexiao.zhiyiyunhu.modules.file.application.FileService;
import com.hexiao.zhiyiyunhu.modules.file.application.PrivateFileStorage;
import com.hexiao.zhiyiyunhu.modules.file.domain.FileObject;
import com.hexiao.zhiyiyunhu.modules.file.infrastructure.FileObjectMapper;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FileAccessSecurityTest {

    private FileObjectMapper mapper;
    private FileService service;

    @BeforeEach
    void setUp() {
        mapper = mock(FileObjectMapper.class);
        service = new FileService(mapper, mock(PrivateFileStorage.class),
                Clock.fixed(Instant.parse("2026-12-05T00:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void stagedFileCannotBeStolenByAnotherAccount() {
        FileObject file = file(FileObject.STAGED, 11L, "REPORT_INPUT");
        when(mapper.selectById(1L)).thenReturn(file);

        assertThatThrownBy(() -> service.attach(22L, "REPORT_INPUT", "REPORT", 8L, List.of(1L)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无权使用");
        verify(mapper, never()).update(isNull(), any());
    }

    @Test
    void attachmentPurposeMustMatch() {
        FileObject file = file(FileObject.STAGED, 11L, "KNOWLEDGE_SOURCE");
        when(mapper.selectById(1L)).thenReturn(file);

        assertThatThrownBy(() -> service.attach(11L, "REPORT_INPUT", "REPORT", 8L, List.of(1L)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("用途");
    }

    @Test
    void attachedFileMustMatchBothBusinessTypeAndId() {
        FileObject file = file(FileObject.ATTACHED, 11L, "REPORT_INPUT");
        file.setBusinessType("KNOWLEDGE");
        file.setBusinessId(8L);
        when(mapper.selectById(1L)).thenReturn(file);

        assertThatThrownBy(() -> service.attach(11L, "REPORT_INPUT", "REPORT", 8L, List.of(1L)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("其他业务对象");
    }

    @Test
    void ownerCanBindWithAtomicConditionalUpdate() {
        FileObject file = file(FileObject.STAGED, 11L, "REPORT_INPUT");
        when(mapper.selectById(1L)).thenReturn(file);
        when(mapper.update(isNull(), any())).thenReturn(1);

        assertThatCode(() -> service.attach(11L, "REPORT_INPUT", "REPORT", 8L, List.of(1L)))
                .doesNotThrowAnyException();
        verify(mapper).update(isNull(), any());
    }

    @Test
    void metadataAndContentShareBusinessAuthorization() {
        FileBusinessAccessHandler handler = mock(FileBusinessAccessHandler.class);
        when(handler.businessType()).thenReturn("REPORT");
        FileAccessAuthorization authorization = new FileAccessAuthorization(List.of(handler));
        CurrentUserView actor = new CurrentUserView(11L, "care", "护理员",
                List.of("CAREGIVER"), List.of("report:read"));
        FileObject attached = file(FileObject.ATTACHED, 99L, "REPORT_INPUT");
        attached.setBusinessType("REPORT");
        attached.setBusinessId(8L);

        authorization.requireReadable(actor, attached);
        verify(handler).requireReadable(actor, 8L, 1L);

        FileObject staged = file(FileObject.STAGED, 99L, "REPORT_INPUT");
        assertThatThrownBy(() -> authorization.requireReadable(actor, staged))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无权访问");
    }

    private FileObject file(String status, Long ownerId, String purpose) {
        FileObject file = new FileObject();
        file.setId(1L);
        file.setStatus(status);
        file.setOwnerUserId(ownerId);
        file.setPurpose(purpose);
        return file;
    }
}
