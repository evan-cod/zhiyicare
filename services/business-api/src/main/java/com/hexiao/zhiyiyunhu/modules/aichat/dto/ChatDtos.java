package com.hexiao.zhiyiyunhu.modules.aichat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class ChatDtos {

    private ChatDtos() {
    }

    public record CreateConversationRequest(@Size(max = 200) String title) {
    }

    public record ConversationView(Long id, String title, Integer messageCount, String updatedAt) {
    }

    public record AssistantProfile(String name, String description, String model) {
    }

    public record MessageView(String messageId, String role, String content,
                              List<CitationView> citations, String createdAt,
                              String answerSource, String retrievalStatus, List<String> warnings) {
    }

    public record CitationView(Long documentId, String documentTitle, Integer documentVersion,
                               String section, String chunkId, String snippet, Integer sourceIndex) {
    }

    /** 恢复查询只暴露持久状态，不透出问题、回答、worker 或 fencing。 */
    public record RequestStatusView(String conversationId, String clientRequestId, String status,
                                    String messageId, String createdAt, String finishedAt) {
    }

    public record AskRequest(@NotBlank @Size(max = 2000) String question,
                             @NotBlank @Size(max = 64)
                             @Pattern(regexp = "^[A-Za-z0-9_-]{1,64}$") String clientRequestId) {
    }
}
