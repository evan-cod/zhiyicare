package com.hexiao.zhiyiyunhu.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hexiao.zhiyiyunhu.modules.aichat.application.ChatService;
import com.hexiao.zhiyiyunhu.modules.aichat.controller.ChatController;
import com.hexiao.zhiyiyunhu.modules.aichat.domain.ChatConversation;
import com.hexiao.zhiyiyunhu.modules.aichat.dto.ChatDtos.AskRequest;
import com.hexiao.zhiyiyunhu.modules.aichat.dto.ChatDtos.RequestStatusView;
import com.hexiao.zhiyiyunhu.modules.aichat.infrastructure.ChatConversationMapper;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.modules.resident.api.ResidentAccessApi;
import com.hexiao.zhiyiyunhu.platform.ai.AiServiceClient;
import com.hexiao.zhiyiyunhu.platform.ai.AiStreamProxy;
import com.hexiao.zhiyiyunhu.platform.redis.RateLimiter;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.BusinessException;
import com.hexiao.zhiyiyunhu.shared.ErrorCode;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class ChatRecoveryTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ChatConversationMapper conversationMapper;
    private AiServiceClient aiClient;
    private ResidentAccessApi accessApi;
    private ChatService service;
    private CurrentUserView user;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                ChatConversation.class);
        conversationMapper = mock(ChatConversationMapper.class);
        aiClient = mock(AiServiceClient.class);
        accessApi = mock(ResidentAccessApi.class);
        service = new ChatService(conversationMapper, aiClient, accessApi);
        user = new CurrentUserView(7L, "synthetic", "合成用户", List.of("CAREGIVER"), List.of("ai:chat"));
    }

    @Test
    void deletedMissingAndForeignConversationsAreAllNotFound() {
        for (ChatConversation conversation : List.of(
                conversation(ChatConversation.DELETED, 7L),
                conversation(ChatConversation.ACTIVE, 8L))) {
            when(conversationMapper.selectById(42L)).thenReturn(conversation);
            assertNotFound(() -> service.messages(42L, user));
            assertNotFound(() -> service.delete(42L, user));
            assertNotFound(() -> service.requestStatus(42L, "req_A-1", user));
            assertNotFound(() -> service.prepareStream(42L, "req_A-1", user));
        }
        when(conversationMapper.selectById(42L)).thenReturn(null);
        assertNotFound(() -> service.prepareStream(42L, "req_A-1", user));
        assertNotFound(() -> service.requestStatus(42L, "req_A-1", user));
        verifyNoInteractions(aiClient);
    }

    @Test
    void failedAiCreationIsRepairedByIdempotentEnsureBeforeFirstQuestion() {
        AtomicReference<ChatConversation> inserted = new AtomicReference<>();
        doAnswer(invocation -> {
            ChatConversation value = invocation.getArgument(0);
            value.setId(42L);
            inserted.set(value);
            return 1;
        }).when(conversationMapper).insert(any(ChatConversation.class));
        when(aiClient.post(eq("/internal/v1/conversations"), any()))
                .thenThrow(new RuntimeException("synthetic AI outage"))
                .thenReturn(objectMapper.createObjectNode());

        Long id = service.create(user, "合成会话");

        assertThat(id).isEqualTo(42L);
        assertThat(inserted.get().getStatus()).isEqualTo(ChatConversation.ACTIVE);
        when(conversationMapper.selectById(42L)).thenReturn(inserted.get());
        when(aiClient.get(anyString(), anyMap())).thenThrow(BusinessException.notFound("请求不存在"));

        assertThatCode(() -> service.prepareStream(42L, "req_A-1", user)).doesNotThrowAnyException();

        verify(aiClient, org.mockito.Mockito.times(2)).post(eq("/internal/v1/conversations"), any());
    }

    @Test
    void recoveryInjectsOwnerAndReturnsOnlyPersistentStatusFields() throws Exception {
        ChatConversation conversation = conversation(ChatConversation.ACTIVE, 7L);
        when(conversationMapper.selectById(42L)).thenReturn(conversation);
        when(aiClient.get(anyString(), anyMap())).thenReturn(objectMapper.readTree("""
                {
                  "conversationId":"42", "clientRequestId":"req_A-1", "status":"COMPLETED",
                  "messageId":"message-1", "createdAt":"2026-12-05T01:00:00+00:00",
                  "finishedAt":"2026-12-05T01:01:00+00:00",
                  "question":"不得透传", "finalResponse":{"assistantContent":"不得透传"},
                  "fencingToken":"不得透传"
                }
                """));

        RequestStatusView result = service.requestStatus(42L, "req_A-1", user);

        assertThat(result.conversationId()).isEqualTo("42");
        assertThat(result.clientRequestId()).isEqualTo("req_A-1");
        assertThat(result.status()).isEqualTo("COMPLETED");
        assertThat(result.messageId()).isEqualTo("message-1");
        assertThat(result.createdAt()).isEqualTo("2026-12-05T01:00:00+00:00");
        assertThat(result.finishedAt()).isEqualTo("2026-12-05T01:01:00+00:00");
        verify(aiClient).get(eq("/internal/v1/conversations/42/requests/req_A-1"),
                eq(Map.of("ownerUserId", "7")));
    }

    @Test
    void invalidRequestIdNeverReachesAiAndDuplicatePreflightIsIdempotencyConflict() throws Exception {
        when(conversationMapper.selectById(42L)).thenReturn(conversation(ChatConversation.ACTIVE, 7L));
        assertThatThrownBy(() -> service.requestStatus(42L, "bad/id", user))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        verifyNoInteractions(aiClient);

        when(aiClient.post(anyString(), any())).thenReturn(objectMapper.createObjectNode());
        when(aiClient.get(anyString(), anyMap())).thenReturn(objectMapper.readTree("""
                {"conversationId":"42","clientRequestId":"req_A-1","status":"COMPLETED"}
                """));
        assertThatThrownBy(() -> service.prepareStream(42L, "req_A-1", user))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT));
    }

    @Test
    void activeDeleteUsesConditionalUpdate() {
        when(conversationMapper.selectById(42L)).thenReturn(conversation(ChatConversation.ACTIVE, 7L));
        when(conversationMapper.update(any(), any())).thenReturn(1);

        assertThatCode(() -> service.delete(42L, user)).doesNotThrowAnyException();

        verify(conversationMapper).update(any(), any());
    }

    @Test
    void publicRecoveryAndStreamRequireChatPermission() {
        ChatService chatService = mock(ChatService.class);
        AiStreamProxy proxy = mock(AiStreamProxy.class);
        PermissionChecker permissions = mock(PermissionChecker.class);
        RateLimiter rateLimiter = mock(RateLimiter.class);
        when(permissions.requirePermission("ai:chat")).thenReturn(user);
        RequestStatusView status = new RequestStatusView("42", "req_A-1", "RUNNING", null,
                "2026-12-05T01:00:00+00:00", null);
        when(chatService.requestStatus(42L, "req_A-1", user)).thenReturn(status);
        when(chatService.userContext(user)).thenReturn(Map.of("userId", 7L));
        ChatController controller = new ChatController(chatService, proxy, permissions, rateLimiter);

        assertThat(controller.requestStatus(42L, "req_A-1").data()).isEqualTo(status);
        SseEmitter emitter = controller.stream(42L, new AskRequest("合成问题", "req_A-1"));

        assertThat(emitter).isNotNull();
        verify(permissions, org.mockito.Mockito.times(2)).requirePermission("ai:chat");
        verify(chatService).prepareStream(42L, "req_A-1", user);
        verify(rateLimiter).checkAiQuestion(7L, 42L, "req_A-1");
        verify(proxy).proxy(eq("/internal/v1/conversations/42/messages/stream"), any(), eq(emitter), any());
    }

    private ChatConversation conversation(String status, Long ownerId) {
        ChatConversation conversation = new ChatConversation();
        conversation.setId(42L);
        conversation.setOwnerId(ownerId);
        conversation.setTitle("合成会话");
        conversation.setStatus(status);
        conversation.setMessageCount(0);
        return conversation;
    }

    private void assertNotFound(org.assertj.core.api.ThrowableAssert.ThrowingCallable callable) {
        assertThatThrownBy(callable).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.code()).isEqualTo(ErrorCode.NOT_FOUND));
    }
}
