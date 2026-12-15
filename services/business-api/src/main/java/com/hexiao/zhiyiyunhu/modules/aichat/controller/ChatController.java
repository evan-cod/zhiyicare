package com.hexiao.zhiyiyunhu.modules.aichat.controller;

import com.hexiao.zhiyiyunhu.modules.aichat.application.ChatService;
import com.hexiao.zhiyiyunhu.modules.aichat.dto.ChatDtos.AskRequest;
import com.hexiao.zhiyiyunhu.modules.aichat.dto.ChatDtos.AssistantProfile;
import com.hexiao.zhiyiyunhu.modules.aichat.dto.ChatDtos.ConversationView;
import com.hexiao.zhiyiyunhu.modules.aichat.dto.ChatDtos.CreateConversationRequest;
import com.hexiao.zhiyiyunhu.modules.aichat.dto.ChatDtos.MessageView;
import com.hexiao.zhiyiyunhu.modules.aichat.dto.ChatDtos.RequestStatusView;
import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import com.hexiao.zhiyiyunhu.platform.ai.AiStreamProxy;
import com.hexiao.zhiyiyunhu.platform.redis.RateLimiter;
import com.hexiao.zhiyiyunhu.platform.security.PermissionChecker;
import com.hexiao.zhiyiyunhu.shared.ApiResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1/ai/conversations")
public class ChatController {

    private final ChatService chatService;
    private final AiStreamProxy proxy;
    private final PermissionChecker permissions;
    private final RateLimiter rateLimiter;

    public ChatController(ChatService chatService, AiStreamProxy proxy, PermissionChecker permissions,
                          RateLimiter rateLimiter) {
        this.chatService = chatService;
        this.proxy = proxy;
        this.permissions = permissions;
        this.rateLimiter = rateLimiter;
    }

    @GetMapping
    public ApiResponse<List<ConversationView>> list() {
        CurrentUserView user = permissions.requirePermission("ai:chat");
        return ApiResponse.of(chatService.list(user));
    }

    @GetMapping("/assistant")
    public ApiResponse<AssistantProfile> assistantProfile() {
        permissions.requirePermission("ai:chat");
        return ApiResponse.of(chatService.assistantProfile());
    }

    @PostMapping
    public ApiResponse<Map<String, Long>> create(@Valid @RequestBody(required = false) CreateConversationRequest request) {
        CurrentUserView user = permissions.requirePermission("ai:chat");
        String title = request == null ? null : request.title();
        return ApiResponse.of(Map.of("id", chatService.create(user, title)));
    }

    @GetMapping("/{id}/messages")
    public ApiResponse<List<MessageView>> messages(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("ai:chat");
        return ApiResponse.of(chatService.messages(id, user));
    }

    @GetMapping("/{id}/requests/{clientRequestId}")
    public ApiResponse<RequestStatusView> requestStatus(@PathVariable Long id,
                                                        @PathVariable String clientRequestId) {
        CurrentUserView user = permissions.requirePermission("ai:chat");
        return ApiResponse.of(chatService.requestStatus(id, clientRequestId, user));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        CurrentUserView user = permissions.requirePermission("ai:chat");
        chatService.delete(id, user);
        return ApiResponse.of(null);
    }

    /**
     * 流式提问。Java 校验会话归属与数据范围后转发给 AI 服务；
     * 浏览器不直连 Python，也不需要知道内部地址。
     */
    @PostMapping("/{id}/messages/stream")
    public SseEmitter stream(@PathVariable Long id, @Valid @RequestBody AskRequest request) {
        CurrentUserView user = permissions.requirePermission("ai:chat");
        chatService.prepareStream(id, request.clientRequestId(), user); // ACTIVE、归属、幂等补建与重试预检
        rateLimiter.checkAiQuestion(user.id(), id, request.clientRequestId());

        SseEmitter emitter = new SseEmitter(180_000L);
        Map<String, Object> body = Map.of(
                "clientRequestId", request.clientRequestId(),
                "question", request.question().trim(),
                "userContext", chatService.userContext(user));
        proxy.proxy("/internal/v1/conversations/" + id + "/messages/stream", body, emitter,
                () -> chatService.touch(id));
        return emitter;
    }
}
