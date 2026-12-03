package com.hexiao.zhiyiyunhu.modules.aichat.application;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.hexiao.zhiyiyunhu.modules.aichat.domain.ChatConversation;
import com.hexiao.zhiyiyunhu.modules.aichat.dto.ChatDtos.CitationView;
import com.hexiao.zhiyiyunhu.modules.aichat.dto.ChatDtos.ConversationView;
import com.hexiao.zhiyiyunhu.modules.aichat.dto.ChatDtos.MessageView;
import com.hexiao.zhiyiyunhu.modules.aichat.infrastructure.ChatConversationMapper;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.platform.ai.AiServiceClient;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChatService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final ChatConversationMapper conversationMapper;
    private final AiServiceClient aiClient;
    private final ResidentAccessApi accessApi;

    public ChatService(ChatConversationMapper conversationMapper, AiServiceClient aiClient,
                       ResidentAccessApi accessApi) {
        this.conversationMapper = conversationMapper;
        this.aiClient = aiClient;
        this.accessApi = accessApi;
    }

    /**
     * 创建会话。
     * 先由 Java 写入归属（ID 是权威值），再用同一个 ID 在 Python 侧建立会话记录，
     * 避免两侧各自生成标识造成对不上。
     */
    @Transactional
    public Long create(CurrentUserView user, String title) {
        ChatConversation conversation = new ChatConversation();
        conversation.setOwnerId(user.id());
        conversation.setTitle(title == null || title.isBlank() ? "新对话" : title.trim());
        conversation.setStatus(ChatConversation.ACTIVE);
        conversation.setMessageCount(0);
        conversationMapper.insert(conversation);
        try {
            aiClient.post("/internal/v1/conversations", Map.of(
                    "conversationId", String.valueOf(conversation.getId()),
                    "ownerUserId", user.id(),
                    "title", conversation.getTitle()));
        } catch (RuntimeException e) {
            // Python 侧建立失败不阻断：会话仍可在稍后提问时自动建立
            conversation.setTitle(conversation.getTitle());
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

    /** 会话在当前平台内的稳定标识：Java 自增 ID 映射为 Python 侧 uuid。 */
    public String externalId(Long conversationId, CurrentUserView user) {
        ChatConversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null || !conversation.getOwnerId().equals(user.id())) {
            throw BusinessException.notFound("会话不存在");
        }
        return String.valueOf(conversationId);
    }

    public List<MessageView> messages(Long conversationId, CurrentUserView user) {
        ChatConversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null || !conversation.getOwnerId().equals(user.id())) {
            throw BusinessException.notFound("会话不存在");
        }
        JsonNode response = aiClient.get("/internal/v1/conversations/" + conversationId
                + "/messages?ownerUserId=" + user.id() + "&limit=100");
        List<MessageView> items = new ArrayList<>();
        for (JsonNode node : response.path("items")) {
            List<CitationView> citations = new ArrayList<>();
            for (JsonNode citation : node.path("citations")) {
                citations.add(new CitationView(citation.path("documentId").asLong(),
                        citation.path("documentTitle").asText(), citation.path("documentVersion").asInt(),
                        citation.path("section").asText(), citation.path("chunkId").asText(),
                        citation.path("snippet").asText()));
            }
            items.add(new MessageView(node.path("messageId").asText(), node.path("role").asText(),
                    node.path("content").asText(), citations, node.path("createdAt").asText()));
        }
        return items;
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
        ChatConversation conversation = conversationMapper.selectById(conversationId);
        if (conversation != null) {
            conversation.setMessageCount((conversation.getMessageCount() == null ? 0 : conversation.getMessageCount()) + 1);
            conversationMapper.updateById(conversation);
        }
    }

    public void rename(Long conversationId, CurrentUserView user, String title) {
        ChatConversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null || !conversation.getOwnerId().equals(user.id())) {
            throw BusinessException.notFound("会话不存在");
        }
        if (title != null && !title.isBlank()) {
            conversation.setTitle(title.trim().substring(0, Math.min(title.trim().length(), 200)));
            conversation.setUpdatedAt(LocalDateTime.now());
            conversationMapper.updateById(conversation);
        }
    }

    @Transactional
    public void delete(Long conversationId, CurrentUserView user) {
        ChatConversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null || !conversation.getOwnerId().equals(user.id())) {
            throw BusinessException.notFound("会话不存在");
        }
        conversation.setStatus(ChatConversation.DELETED);
        conversationMapper.updateById(conversation);
    }
}
