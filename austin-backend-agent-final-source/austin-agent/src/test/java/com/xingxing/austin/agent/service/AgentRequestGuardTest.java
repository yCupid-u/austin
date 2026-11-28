package com.xingxing.austin.agent.service;

import com.xingxing.austin.agent.config.AgentProperties;
import com.xingxing.austin.agent.exception.AgentApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentRequestGuardTest {

    @Test
    void shouldRejectInvalidApiKey() {
        AgentProperties properties = new AgentProperties();
        properties.getSecurity().setApiKeyEnabled(true);
        properties.getSecurity().setApiKey("expected");
        AgentRequestGuard guard = new AgentRequestGuard(properties);

        AgentApiException exception = assertThrows(AgentApiException.class,
                () -> guard.check("wrong", "operator", "client"));

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());
    }

    @Test
    void shouldApplyPerClientRateLimit() {
        AgentProperties properties = new AgentProperties();
        properties.getRateLimit().setRequestsPerMinute(1);
        AgentRequestGuard guard = new AgentRequestGuard(properties);

        assertDoesNotThrow(() -> guard.check(null, "operator", "client-a"));
        AgentApiException exception = assertThrows(AgentApiException.class,
                () -> guard.check(null, "operator", "client-a"));

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, exception.getStatus());
    }
}
