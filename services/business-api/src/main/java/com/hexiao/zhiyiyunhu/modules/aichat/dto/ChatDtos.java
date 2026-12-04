package com.hexiao.zhiyiyunhu.modules.aichat.dto;

import jakarta.validation.constraints.NotBlank;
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

    public record AskRequest(@NotBlank @Size(max = 2000) String question,
                             @NotBlank @Size(max = 64) String clientRequestId) {
    }
}
