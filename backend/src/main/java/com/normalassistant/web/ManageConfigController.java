package com.normalassistant.web;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.normalassistant.conversation.ConversationChatService;
import com.normalassistant.runtime.RuntimeConfigEntry;
import com.normalassistant.runtime.RuntimeConfigService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/** 管理端运行参数（global / conversation 覆盖）接口，local 优先于 global。 */
@RestController
@RequestMapping("/api/manage/configs")
public class ManageConfigController {

    private final RuntimeConfigService runtimeConfigService;
    private final ConversationChatService conversationChatService;

    public ManageConfigController(
            RuntimeConfigService runtimeConfigService,
            ConversationChatService conversationChatService) {
        this.runtimeConfigService = runtimeConfigService;
        this.conversationChatService = conversationChatService;
    }

    @GetMapping
    public ConfigOverview overview() {
        List<RuntimeConfigEntry> overrides = runtimeConfigService.listAll().stream()
                .filter(entry -> RuntimeConfigService.SCOPE_CONVERSATION.equals(entry.scope()))
                .toList();
        return new ConfigOverview(
                runtimeConfigService.definitions(),
                runtimeConfigService.listGlobal(),
                overrides);
    }

    @PutMapping("/global")
    public ConfigOverview updateGlobal(@Valid @RequestBody ConfigValuesRequest request) {
        runtimeConfigService.upsertGlobal(request.values());
        return overview();
    }

    @DeleteMapping("/global")
    public ConfigOverview deleteGlobalOverride(@RequestParam String key) {
        runtimeConfigService.deleteGlobalOverride(key);
        return overview();
    }

    @PutMapping("/conversations/{conversationId}")
    public ConfigOverview updateConversation(
            @PathVariable long conversationId,
            @Valid @RequestBody ConfigValuesRequest request) {
        conversationChatService.getConversation(conversationId);
        runtimeConfigService.upsertConversation(conversationId, request.values());
        return overview();
    }

    @DeleteMapping("/conversations/{conversationId}")
    public ConfigOverview deleteConversationOverride(
            @PathVariable long conversationId,
            @RequestParam String key) {
        conversationChatService.getConversation(conversationId);
        runtimeConfigService.deleteConversationOverride(conversationId, key);
        return overview();
    }

    public record ConfigValuesRequest(@NotNull Map<String, String> values) {
    }

    public record ConfigOverview(
            List<RuntimeConfigService.Definition> definitions,
            List<RuntimeConfigEntry> global,
            List<RuntimeConfigEntry> conversationOverrides) {
    }
}
