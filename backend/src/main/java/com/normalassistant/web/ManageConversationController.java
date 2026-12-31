package com.normalassistant.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.normalassistant.conversation.ConversationChatService;
import com.normalassistant.web.dto.ChatMessageResponse;
import com.normalassistant.web.dto.ConversationResponse;
import com.normalassistant.web.dto.DebugModeRequest;

import jakarta.validation.Valid;

/** 管理端会话与聊天记录查看接口（仅 admin）：可查看全部用户会话、消息与 debug 链路，并切换会话 debug。 */
@RestController
@RequestMapping("/api/manage/conversations")
public class ManageConversationController {

    private final ConversationChatService chatService;

    public ManageConversationController(ConversationChatService chatService) {
        this.chatService = chatService;
    }

    @GetMapping
    public List<ConversationResponse> list(@RequestParam(required = false) Long userId) {
        return chatService.listAllConversations(userId).stream()
                .map(ConversationResponse::from)
                .toList();
    }

    @GetMapping("/{conversationId}")
    public ConversationResponse get(@PathVariable long conversationId) {
        return ConversationResponse.from(chatService.getConversation(conversationId));
    }

    @GetMapping("/{conversationId}/messages")
    public List<ChatMessageResponse> messages(@PathVariable long conversationId) {
        return chatService.listMessages(conversationId).stream()
                .map(ChatMessageResponse::from)
                .toList();
    }

    @PutMapping("/{conversationId}/debug")
    public ConversationResponse setDebug(
            @PathVariable long conversationId,
            @Valid @RequestBody DebugModeRequest request) {
        return ConversationResponse.from(
                chatService.setDebugEnabledAsAdmin(conversationId, request.enabled()));
    }
}
