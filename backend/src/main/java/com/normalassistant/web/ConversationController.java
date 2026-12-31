package com.normalassistant.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.normalassistant.auth.AuthException;
import com.normalassistant.auth.CurrentUser;
import com.normalassistant.conversation.ChatExchange;
import com.normalassistant.conversation.ConversationChatService;
import com.normalassistant.conversation.ConversationRecord;
import com.normalassistant.conversation.ConversationStreamEvent;
import com.normalassistant.generation.ChatGenerationException;
import com.normalassistant.web.dto.ApiErrorResponse;
import com.normalassistant.web.dto.ChatMessageResponse;
import com.normalassistant.web.dto.ConversationResponse;
import com.normalassistant.web.dto.CreateConversationRequest;
import com.normalassistant.web.dto.DebugModeRequest;
import com.normalassistant.web.dto.RenameConversationRequest;
import com.normalassistant.web.dto.SendMessageRequest;

import jakarta.validation.Valid;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import tools.jackson.databind.json.JsonMapper;

/** chat 端会话与问答接口，所有操作都限定在当前登录用户自己的会话内。 */
@RestController
@RequestMapping("/api/conversations")
public class ConversationController {

    private static final Logger log = LoggerFactory.getLogger(ConversationController.class);

    private final ConversationChatService chatService;
    private final JsonMapper jsonMapper;
    private final long sseTimeoutMs;

    @Autowired
    public ConversationController(
            ConversationChatService chatService,
            JsonMapper jsonMapper,
            @Value("${normalassistant.web.sse-timeout-ms:180000}") long sseTimeoutMs) {
        this.chatService = chatService;
        this.jsonMapper = jsonMapper;
        this.sseTimeoutMs = sseTimeoutMs;
    }

    public ConversationController(ConversationChatService chatService, JsonMapper jsonMapper) {
        this(chatService, jsonMapper, 180_000L);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ConversationResponse create(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @RequestBody(required = false) CreateConversationRequest request) {
        String title = request == null ? null : request.title();
        long conversationId = chatService.createConversation(currentUser.id(), title);
        return ConversationResponse.from(
                chatService.getOwnedConversation(conversationId, currentUser.id()));
    }

    @GetMapping
    public List<ConversationResponse> list(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser) {
        return chatService.listConversations(currentUser.id()).stream()
                .map(ConversationResponse::from)
                .toList();
    }

    @GetMapping("/{conversationId}")
    public ConversationResponse get(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @PathVariable long conversationId) {
        ConversationRecord conversation =
                chatService.getOwnedConversation(conversationId, currentUser.id());
        return ConversationResponse.from(conversation);
    }

    @PatchMapping("/{conversationId}")
    public ConversationResponse rename(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @PathVariable long conversationId,
            @Valid @RequestBody RenameConversationRequest request) {
        return ConversationResponse.from(
                chatService.renameConversation(conversationId, currentUser.id(), request.title()));
    }

    @DeleteMapping("/{conversationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @PathVariable long conversationId) {
        chatService.deleteConversation(conversationId, currentUser.id());
    }

    @PutMapping("/{conversationId}/debug")
    public ConversationResponse setDebug(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @PathVariable long conversationId,
            @Valid @RequestBody DebugModeRequest request) {
        if (!currentUser.isAdmin()) {
            throw new AuthException(AuthException.Kind.FORBIDDEN, "只有管理员可以开启调试模式");
        }
        return ConversationResponse.from(
                chatService.setDebugEnabled(conversationId, currentUser.id(), request.enabled()));
    }

    @GetMapping("/{conversationId}/messages")
    public List<ChatMessageResponse> messages(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @PathVariable long conversationId) {
        boolean admin = currentUser.isAdmin();
        return chatService.listMessagesForUser(conversationId, currentUser.id()).stream()
                .map(ChatMessageResponse::from)
                .map(message -> ChatResponseSanitizer.sanitize(message, admin))
                .toList();
    }

    /** 非流式问答，便于调试或前端不支持 SSE 时使用。 */
    @PostMapping("/{conversationId}/messages")
    public ChatExchange answer(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @PathVariable long conversationId,
            @Valid @RequestBody SendMessageRequest request) {
        ChatExchange exchange = chatService.askForUser(
                conversationId, currentUser.id(), request.question(), currentUser.isAdmin());
        return ChatResponseSanitizer.sanitize(exchange, currentUser.isAdmin());
    }

    /** SSE 流式问答：delta 事件推送文本增量，done 事件推送落库后的完整结果。 */
    @PostMapping(
            value = "/{conversationId}/messages/stream",
            produces = MediaType.TEXT_EVENT_STREAM_VALUE + ";charset=UTF-8")
    public SseEmitter stream(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @PathVariable long conversationId,
            @Valid @RequestBody SendMessageRequest request) {
        Flux<ConversationStreamEvent> events =
                chatService.streamForUser(
                        conversationId, currentUser.id(), request.question(), currentUser.isAdmin());
        boolean admin = currentUser.isAdmin();
        SseEmitter emitter = new SseEmitter(sseTimeoutMs);
        AtomicReference<Disposable> subscriptionRef = new AtomicReference<>();

        emitter.onCompletion(() -> dispose(subscriptionRef));
        emitter.onError(error -> dispose(subscriptionRef));
        emitter.onTimeout(() -> {
            dispose(subscriptionRef);
            try {
                sendEvent(emitter, "error", new ApiErrorResponse("SSE_TIMEOUT", "流式响应超时"));
            } catch (Exception ex) {
                log.debug("SSE 超时事件发送失败：{}", ex.getMessage());
            }
            completeQuietly(emitter);
        });

        Disposable subscription = events.subscribe(
                event -> {
                    try {
                        if (event instanceof ConversationStreamEvent.Delta delta) {
                            if (delta.text() != null && !delta.text().isEmpty()) {
                                sendEvent(emitter, "delta", new DeltaPayload(delta.text()));
                            }
                        } else if (event instanceof ConversationStreamEvent.Done done) {
                            ChatExchange exchange = ChatResponseSanitizer.sanitize(done.exchange(), admin);
                            sendEvent(emitter, "done", exchange);
                        }
                    } catch (Exception ex) {
                        dispose(subscriptionRef);
                        log.debug("SSE 发送事件失败，客户端可能已断开：{}", ex.getMessage());
                    }
                },
                error -> {
                    log.warn("SSE 问答流失败：conversationId={}，error={}", conversationId, error.getMessage());
                    try {
                        sendEvent(emitter, "error",
                                new ApiErrorResponse("STREAM_ERROR", publicMessage(error)));
                    } catch (Exception ex) {
                        log.debug("SSE 错误事件发送失败：{}", ex.getMessage());
                    } finally {
                        completeQuietly(emitter);
                    }
                },
                () -> completeQuietly(emitter));
        subscriptionRef.set(subscription);
        return emitter;
    }

    private void sendEvent(SseEmitter emitter, String eventName, Object payload) throws IOException {
        String json;
        try {
            json = jsonMapper.writeValueAsString(payload);
        } catch (RuntimeException ex) {
            throw new IOException("序列化 SSE 事件失败", ex);
        }
        emitter.send(SseEmitter.event().name(eventName).data(
                json.getBytes(StandardCharsets.UTF_8), MediaType.APPLICATION_OCTET_STREAM));
    }

    private static void completeQuietly(SseEmitter emitter) {
        try {
            emitter.complete();
        } catch (Exception ignored) {
            // 客户端已断开时忽略
        }
    }

    private static void dispose(AtomicReference<Disposable> subscriptionRef) {
        Disposable subscription = subscriptionRef.get();
        if (subscription != null && !subscription.isDisposed()) {
            subscription.dispose();
        }
    }

    private static String publicMessage(Throwable error) {
        if (error instanceof ChatGenerationException) {
            return "生成回答失败，请稍后重试";
        }
        if (error == null || error.getMessage() == null || error.getMessage().isBlank()) {
            return "生成回答失败，请稍后重试";
        }
        return error.getMessage();
    }

    private record DeltaPayload(String text) {
    }
}
