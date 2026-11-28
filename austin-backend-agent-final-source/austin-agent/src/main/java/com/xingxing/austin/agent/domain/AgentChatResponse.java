package com.xingxing.austin.agent.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentChatResponse {
    private String requestId;
    private String processedAt;
    private long durationMs;
    private String answer;
    private boolean modelEnhanced;
    private AgentDiagnosis diagnosis;
}
