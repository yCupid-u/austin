package com.xingxing.austin.agent.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentDiagnosis {
    private String messageId;
    private String currentStage;
    private String conclusion;
    private String confidence;
    private List<String> evidence;
    private List<String> suggestions;
    private List<AgentTimelineItem> timeline;
}
