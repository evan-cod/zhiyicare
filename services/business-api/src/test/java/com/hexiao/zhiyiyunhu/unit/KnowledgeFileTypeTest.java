package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hexiao.zhiyiyunhu.modules.file.application.FileService;
import com.hexiao.zhiyiyunhu.modules.file.application.PrivateFileStorage;
import com.hexiao.zhiyiyunhu.modules.file.infrastructure.FileObjectMapper;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Arrays;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class KnowledgeFileTypeTest {

    private static final String DOCX_TYPE =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private FileObjectMapper mapper;
    private PrivateFileStorage storage;
    private FileService service;

    @BeforeEach
    void setUp() {
        mapper = mock(FileObjectMapper.class);
        storage = mock(PrivateFileStorage.class);
        service = new FileService(mapper, storage, Clock.systemUTC());
    }

    @Test
    void rejectsForgedPdfAndDocxBeforeWritingStorage() {
        MockMultipartFile pdf = new MockMultipartFile("file", "forged.pdf", "application/pdf",
                "not a pdf".getBytes(StandardCharsets.UTF_8));
        MockMultipartFile docx = new MockMultipartFile("file", "forged.docx", DOCX_TYPE,
                "not a docx".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> service.stage(1L, pdf, "KNOWLEDGE_SOURCE"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.UNSUPPORTED_MEDIA_TYPE));
        assertThatThrownBy(() -> service.stage(1L, docx, "KNOWLEDGE_SOURCE"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.UNSUPPORTED_MEDIA_TYPE));
        verify(storage, never()).store(any(), any());
    }

    @Test
    void acceptsKnowledgeMagicButDoesNotWidenReportInput() throws Exception {
        byte[] pdf = "%PDF-1.7\nsynthetic".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile upload = new MockMultipartFile("file", "knowledge.pdf", "application/pdf", pdf);
        when(storage.store(any(), any())).thenAnswer(invocation -> {
            ByteArrayInputStream input = new ByteArrayInputStream(((java.io.InputStream) invocation.getArgument(0)).readAllBytes());
            byte[] bytes = input.readAllBytes();
            return new PrivateFileStorage.Stored("synthetic.pdf", HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(bytes)), bytes.length);
        });

        assertThat(service.stage(1L, upload, "KNOWLEDGE_SOURCE").sha256()).hasSize(64);
        MockMultipartFile reportDocx = new MockMultipartFile("file", "report.docx", DOCX_TYPE,
                new byte[]{'P', 'K', 3, 4, 0});
        assertThatThrownBy(() -> service.stage(1L, reportDocx, "REPORT_INPUT"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.UNSUPPORTED_MEDIA_TYPE));
    }

    @Test
    void rejectsUnknownPurpose() {
        MockMultipartFile upload = new MockMultipartFile("file", "knowledge.pdf", "application/pdf",
                "%PDF-1.7".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> service.stage(1L, upload, "ARBITRARY"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("用途");
    }

    @Test
    void stagedTextCannotBypassSizeEncodingOrCharacterLimits() {
        byte[] oversized = new byte[512 * 1024 + 1];
        Arrays.fill(oversized, (byte) 'a');
        MockMultipartFile tooManyBytes = new MockMultipartFile(
                "file", "large.txt", "text/plain", oversized);
        MockMultipartFile nonUtf8 = new MockMultipartFile(
                "file", "legacy.txt", "text/plain", new byte[]{(byte) 0xc3, (byte) 0x28});
        MockMultipartFile tooManyChars = new MockMultipartFile(
                "file", "long.md", "text/markdown", "a".repeat(200_001).getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> service.stage(1L, tooManyBytes, "KNOWLEDGE_SOURCE"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCode.PAYLOAD_TOO_LARGE));
        assertThatThrownBy(() -> service.stage(1L, nonUtf8, "KNOWLEDGE_SOURCE"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getMessage()).contains("UTF-8"));
        assertThatThrownBy(() -> service.stage(1L, tooManyChars, "KNOWLEDGE_SOURCE"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCode.PAYLOAD_TOO_LARGE));
        verify(storage, never()).store(any(), any());
    }

    @Test
    void stagedDatabaseFailureDeletesUntrackedStoredBytes() {
        MockMultipartFile upload = new MockMultipartFile("file", "knowledge.pdf", "application/pdf",
                "%PDF-1.7".getBytes(StandardCharsets.UTF_8));
        when(storage.store(any(), any())).thenReturn(new PrivateFileStorage.Stored(
                "synthetic.pdf", "a".repeat(64), 8));
        when(mapper.insert(any(com.hexiao.zhiyiyunhu.modules.file.domain.FileObject.class)))
                .thenThrow(new IllegalStateException("synthetic database failure"));

        assertThatThrownBy(() -> service.stage(1L, upload, "KNOWLEDGE_SOURCE"))
                .isInstanceOf(IllegalStateException.class);
        verify(storage).delete("synthetic.pdf");
    }
}
