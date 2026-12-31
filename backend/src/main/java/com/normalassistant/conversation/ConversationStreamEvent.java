package com.normalassistant.conversation;

/** 带持久化结果的会话流式事件：文本增量，或最终完成并返回消息 id 与完整回答。 */
public sealed interface ConversationStreamEvent
        permits ConversationStreamEvent.Delta, ConversationStreamEvent.Done {

    record Delta(String text) implements ConversationStreamEvent {
        public Delta {
            text = text == null ? "" : text;
        }
    }

    record Done(ChatExchange exchange) implements ConversationStreamEvent {
        public Done {
            if (exchange == null) {
                throw new IllegalArgumentException("exchange 不能为空");
            }
        }
    }
}
