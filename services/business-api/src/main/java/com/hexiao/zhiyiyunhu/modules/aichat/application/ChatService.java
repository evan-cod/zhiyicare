package com.hexiao.zhiyiyunhu.modules.aichat.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.hexiao.zhiyiyunhu.modules.aichat.domain.ChatConversation;
import com.hexiao.zhiyiyunhu.modules.aichat.dto.ChatDtos.AssistantProfile;
import com.hexiao.zhiyiyunhu.modules.aichat.dto.ChatDtos.CitationView;
import com.hexiao.zhiyiyunhu.modules.aichat.dto.ChatDtos.ConversationView;
import com.hexiao.zhiyiyunhu.modules.aichat.dto.ChatDtos.MessageView;
import com.hexiao.zhiyiyunhu.modules.aichat.dto.ChatDtos.RequestStatusView;
import com.hexiao.zhiyiyunhu.modules.aichat.infrastructure.ChatConversationMapper;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.platform.ai.AiServiceClient;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChatService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final Pattern CLIENT_REQUEST_ID = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

    private final ChatConversationMapper conversationMapper;
    private final AiServiceClient aiClient;
    private final ResidentAccessApi accessApi;

    public ChatService(ChatConversationMapper conversationMapper, AiServiceClient aiClient,
                       ResidentAccessApi accessApi) {
        this.conversationMapper = conversationMapper;
        this.aiClient = aiClient;
        this.accessApi = accessApi;
    }

    /** Java 自增 ID 和 owner 是两侧会话归属的权威值。AI 创建失败允许首次提问补建。 */
    @Transactional
    public Long create(CurrentUserView user, String title) {
        ChatConversation conversation = new ChatConversation();
        conversation.setOwnerId(user.id());
        conversation.setTitle(title == null || title.isBlank() ? "新对话" : title.trim());
        conversation.setStatus(ChatConversation.ACTIVE);
        conversation.setMessageCount(0);
        conversationMapper.insert(conversation);
        try {
            ensureAiConversation(conversation);
        } catch (RuntimeException e) {
            // 不回滚 MySQL 归属记录；prepareStream 会通过幂等 ensure 补建。
        }
        return conversation.getId();
    }

    public List<ConversationView> list(CurrentUserView user) {
        return conversationMapper.selectList(Wrappers.<ChatConversation>lambdaQuery()
                        .eq(ChatConversation::getOwnerId, user.id())
                        .eq(ChatConversation::getStatus, ChatConversation.ACTIVE)
                        .orderByDesc(ChatConversation::getUpdatedAt))
                .stream().map(c -> new ConversationView(c.getId(), c.getTitle(), c.getMessageCount(),
                        c.getUpdatedAt() == null ? null : c.getUpdatedAt().format(TS)))
                .toList();
    }

    public AssistantProfile assistantProfile() {
        JsonNode profile = aiClient.get("/internal/v1/conversations/assistant");
        return new AssistantProfile(profile.path("name").asText(),
                profile.path("description").asText(), profile.path("model").asText());
    }

    /** 流式提问前的 ACTIVE 校验、AI 幂等补建和传输重试预检，不调用模型。 */
    public void prepareStream(Long conversationId, String clientRequestId, CurrentUserView user) {
        validateClientRequestId(clientRequestId);
        ChatConversation conversation = requireActive(conversationId, user);
        ensureAiConversation(conversation);
        try {
            fetchRequestStatus(conversation, clientRequestId, user);
        } catch (BusinessException e) {
            if (e.code() == ErrorCode.NOT_FOUND) {
                return;
            }
            throw e;
        }
        // 同一标识已存在时不再建立 SSE，更不会再次收费调用模型。
        throw new BusinessException(ErrorCode.IDEMPOTENCY_CONFLICT,
                "这条问题已经提交，请通过恢复接口查询状态");
    }

    public List<MessageView> messages(Long conversationId, CurrentUserView user) {
        requireActive(conversationId, user);
        JsonNode response = aiClient.get("/internal/v1/conversations/" + conversationId + "/messages",
                Map.of("ownerUserId", String.valueOf(user.id()), "limit", "100"));
        List<MessageView> items = new ArrayList<>();
        for (JsonNode node : response.path("items")) {
            List<CitationView> citations = new ArrayList<>();
            for (JsonNode citation : node.path("citations")) {
                citations.add(new CitationView(citation.path("documentId").asLong(),
                        citation.path("documentTitle").asText(), citation.path("documentVersion").asInt(),
                        citation.path("section").asText(), citation.path("chunkId").asText(),
                        citation.path("snippet").asText(),
                        citation.hasNonNull("sourceIndex") ? citation.path("sourceIndex").asInt() : null));
            }
            List<String> warnings = new ArrayList<>();
            node.path("warnings").forEach(w -> warnings.add(w.asText()));
            items.add(new MessageView(node.path("messageId").asText(), node.path("role").asText(),
                    node.path("content").asText(), citations, node.path("createdAt").asText(),
                    node.path("answerSource").asText(null), node.path("retrievalStatus").asText(null), warnings));
        }
        return items;
    }

    public RequestStatusView requestStatus(Long conversationId, String clientRequestId,
                                           CurrentUserView user) {
        validateClientRequestId(clientRequestId);
        ChatConversation conversation = requireActive(conversationId, user);
        return fetchRequestStatus(conversation, clientRequestId, user);
    }

    private RequestStatusView fetchRequestStatus(ChatConversation conversation, String clientRequestId,
                                                 CurrentUserView user) {
        Long conversationId = conversation.getId();
        String path = "/internal/v1/conversations/" + conversationId + "/requests/"
                + AiServiceClient.encode(clientRequestId);
        JsonNode response = aiClient.get(path, Map.of("ownerUserId", String.valueOf(user.id())));
        return new RequestStatusView(
                response.path("conversationId").asText(),
                response.path("clientRequestId").asText(),
                response.path("status").asText(),
                response.path("messageId").asText(null),
                response.path("createdAt").asText(null),
                response.path("finishedAt").asText(null));
    }

    private void validateClientRequestId(String clientRequestId) {
        if (clientRequestId == null || !CLIENT_REQUEST_ID.matcher(clientRequestId).matches()) {
            throw BusinessException.invalid("clientRequestId 须为 1–64 位字母、数字、下划线或连字符");
        }
    }

    private ChatConversation requireActive(Long conversationId, CurrentUserView user) {
        ChatConversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null || !conversation.getOwnerId().equals(user.id())
                || !ChatConversation.ACTIVE.equals(conversation.getStatus())) {
            throw BusinessException.notFound("会话不存在");
        }
        return conversation;
    }

    private void ensureAiConversation(ChatConversation conversation) {
        aiClient.post("/internal/v1/conversations", Map.of(
                "conversationId", String.valueOf(conversation.getId()),
                "ownerUserId", conversation.getOwnerId(),
                "title", conversation.getTitle()));
    }

    /** 组装 AI 授权上下文：由 Java 派生，不采信浏览器提交的角色。 */
    public Map<String, Object> userContext(CurrentUserView user) {
        List<Long> scope = accessApi.scopedResidentIds(user.id(), user.isSupervisor());
        Map<String, Object> context = new HashMap<>();
        context.put("userId", user.id());
        context.put("roles", user.roles());
        context.put("supervisor", user.isSupervisor());
        // null 表示全机构；显式传空数组表示无任何可见老人，两者语义不同
        context.put("residentScope", scope);
        return context;
    }

    @Transactional
    public void touch(Long conversationId) {
        conversationMapper.update(null, Wrappers.<ChatConversation>lambdaUpdate()
                .eq(ChatConversation::getId, conversationId)
                .eq(ChatConversation::getStatus, ChatConversation.ACTIVE)
                .set(ChatConversation::getUpdatedAt, LocalDateTime.now())
                .setSql("message_count = message_count + 1"));
    }

    @Transactional
    public void delete(Long conversationId, CurrentUserView user) {
        requireActive(conversationId, user);
        int updated = conversationMapper.update(null, Wrappers.<ChatConversation>lambdaUpdate()
                .eq(ChatConversation::getId, conversationId)
                .eq(ChatConversation::getOwnerId, user.id())
                .eq(ChatConversation::getStatus, ChatConversation.ACTIVE)
                .set(ChatConversation::getStatus, ChatConversation.DELETED)
                .set(ChatConversation::getUpdatedAt, LocalDateTime.now()));
        if (updated != 1) {
            // 并发删除或状态变化对外仍是不可见。
            throw BusinessException.notFound("会话不存在");
        }
    }
}
