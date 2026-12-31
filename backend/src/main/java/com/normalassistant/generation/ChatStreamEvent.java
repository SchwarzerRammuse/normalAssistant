package com.normalassistant.generation;

/** 生成阶段的流式事件：文本增量，或最终完成并携带完整回答。 */
public sealed interface ChatStreamEvent permits ChatStreamEvent.Delta, ChatStreamEvent.Done {

    record Delta(String text) implements ChatStreamEvent {
        public Delta {
            text = text == null ? "" : text;
        }
    }

    record Done(ChatAnswer answer) implements ChatStreamEvent {
        public Done {
            if (answer == null) {
                throw new IllegalArgumentException("answer 不能为空");
            }
        }
    }
}
