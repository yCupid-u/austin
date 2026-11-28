package com.xingxing.austin.agent.service;

import com.xingxing.austin.agent.domain.AgentChatResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Slf4j
@Service
public class AgentAuditService {

    public void record(String requestId, String tenantId, String operatorId,
                       String messageId, AgentChatResponse response, long durationMs) {
        String stage = response.getDiagnosis() == null ? "NO_DIAGNOSIS"
                : response.getDiagnosis().getCurrentStage();
        log.info("agent_audit requestId={} tenantId={} operatorId={} messageIdHash={} "
                        + "stage={} modelEnhanced={} durationMs={}",
                safe(requestId), safe(tenantId), safe(operatorId), hash(messageId),
                safe(stage), response.isModelEnhanced(), durationMs);
    }

    private String hash(String value) {
        if (value == null || value.isEmpty()) {
            return "-";
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                result.append(String.format("%02x", digest[i]));
            }
            return result.toString();
        } catch (Exception ignored) {
            return "hash-unavailable";
        }
    }

    private String safe(String value) {
        if (value == null || value.trim().isEmpty()) {
            return "-";
        }
        return value.replaceAll("[\\r\\n\\t]", "_");
    }
}
