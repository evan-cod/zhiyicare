package com.hexiao.zhiyiyunhu.modules.knowledge.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class KnowledgeDtos {

    private KnowledgeDtos() {
    }

    public record CreateDocumentRequest(@NotBlank @Size(max = 200) String title,
                                        @Size(max = 500) String description,
                                        @Size(max = 32) String category) {
    }

    /** 新版本内容：文件与纯文本二选一，纯文本便于粘贴 SOP。 */
    public record CreateVersionRequest(@Size(max = 200000) String sourceText, Long fileId) {
    }

    public record DocumentView(Long id, String title, String description, String category,
                               String status, Long activeVersionId, ActiveVersionView activeVersion,
                               List<VersionView> versions, String updatedAt) {
    }

    public record ActiveVersionView(Long id, Integer versionNo, Integer chunkCount, String publishedAt) {
    }

    public record VersionView(Long id, Integer versionNo, String ingestStatus, String publishStatus,
                              Integer chunkCount, String embeddingModel, String errorMessage,
                              String createdAt, String publishedAt, boolean hasFile) {
    }

    public record DocumentListItem(Long id, String title, String category, String status,
                                   Integer activeVersionNo, Integer chunkCount, String updatedAt) {
    }
}
