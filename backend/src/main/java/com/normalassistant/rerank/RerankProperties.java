package com.normalassistant.rerank;

import java.time.Duration;

/** rerank 服务配置；默认连接硅基流动的 rerank 接口。 */
public record RerankProperties(
        String baseUrl,
        String apiKey,
        String model,
        Duration connectTimeout,
        Duration readTimeout) {

    public RerankProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("rerank baseUrl 不能为空");
        }
        baseUrl = stripTrailingSlash(baseUrl.trim());
        apiKey = apiKey == null ? "" : apiKey.trim();
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("rerank model 不能为空");
        }
        model = model.trim();
        if (connectTimeout == null || connectTimeout.isZero() || connectTimeout.isNegative()) {
            throw new IllegalArgumentException("rerank connectTimeout 必须大于 0");
        }
        if (readTimeout == null || readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("rerank readTimeout 必须大于 0");
        }
    }

    private static String stripTrailingSlash(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '/') {
            end--;
        }
        return value.substring(0, end);
    }
}
