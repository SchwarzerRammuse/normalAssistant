package com.normalassistant.runtime;

import java.util.List;
import java.util.Optional;

/** runtime_config 持久化操作。 */
public interface RuntimeConfigRepository {

    List<RuntimeConfigEntry> findAll();

    List<RuntimeConfigEntry> findByScope(String scope, long scopeId);

    Optional<RuntimeConfigEntry> findOne(String scope, long scopeId, String configKey);

    void upsert(String scope, long scopeId, String configType, String configKey, String configValue);

    void delete(String scope, long scopeId, String configKey);
}
