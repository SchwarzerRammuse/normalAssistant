package com.normalassistant.runtime;

/** 运行参数提供者接口，便于业务层解耦和单测替换。 */
public interface RuntimeParamProvider {

    EffectiveParams resolve(long conversationId);
}
