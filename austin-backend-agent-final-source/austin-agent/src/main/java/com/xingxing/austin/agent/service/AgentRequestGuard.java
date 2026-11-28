package com.xingxing.austin.agent.service;

import com.xingxing.austin.agent.config.AgentProperties;
import com.xingxing.austin.agent.exception.AgentApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class AgentRequestGuard {

    private static final long WINDOW_MILLIS = 60_000L;

    private final AgentProperties properties;
    private final ConcurrentHashMap<String, WindowCounter> counters = new ConcurrentHashMap<>();

    public AgentRequestGuard(AgentProperties properties) {
        this.properties = properties;
    }

    public void check(String apiKey, String operatorId, String clientId) {
        checkCredential(apiKey, operatorId);
        checkRateLimit(clientId);
    }

    private void checkCredential(String apiKey, String operatorId) {
        AgentProperties.Security security = properties.getSecurity();
        if (security.isOperatorRequired() && isBlank(operatorId)) {
            throw new AgentApiException(HttpStatus.UNAUTHORIZED, "缺少 X-Operator-Id");
        }
        if (!security.isApiKeyEnabled()) {
            return;
        }
        if (isBlank(security.getApiKey())) {
            throw new AgentApiException(HttpStatus.SERVICE_UNAVAILABLE, "Agent API Key 未正确配置");
        }
        byte[] expected = security.getApiKey().getBytes(StandardCharsets.UTF_8);
        byte[] actual = (apiKey == null ? "" : apiKey).getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, actual)) {
            throw new AgentApiException(HttpStatus.UNAUTHORIZED, "Agent 访问凭证无效");
        }
    }

    private void checkRateLimit(String clientId) {
        if (!properties.getRateLimit().isEnabled()) {
            return;
        }
        int limit = Math.max(1, properties.getRateLimit().getRequestsPerMinute());
        long now = System.currentTimeMillis();
        String key = isBlank(clientId) ? "anonymous" : clientId;
        WindowCounter counter = counters.compute(key, (ignored, current) -> {
            if (current == null || now - current.windowStart >= WINDOW_MILLIS) {
                return new WindowCounter(now);
            }
            current.count.incrementAndGet();
            return current;
        });
        if (counter.count.get() > limit) {
            throw new AgentApiException(HttpStatus.TOO_MANY_REQUESTS, "请求过于频繁，请稍后重试");
        }
        if (counters.size() > 10_000) {
            counters.entrySet().removeIf(entry -> now - entry.getValue().windowStart >= WINDOW_MILLIS);
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static class WindowCounter {
        private final long windowStart;
        private final AtomicInteger count = new AtomicInteger(1);

        private WindowCounter(long windowStart) {
            this.windowStart = windowStart;
        }
    }
}
