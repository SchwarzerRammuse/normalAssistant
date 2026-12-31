package com.normalassistant.runtime;

import java.time.LocalDateTime;

/** runtime_config 表记录：global / conversation 两级的运行参数。 */
public record RuntimeConfigEntry(
        long id,
        String scope,
        long scopeId,
        String configType,
        String configKey,
        String configValue,
        LocalDateTime updatedAt) {
}
