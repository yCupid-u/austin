package com.xingxing.austin.agent.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentTimelineItem {
    private Integer state;
    private String stateName;
    private String description;
    private Long businessId;
    private Long timestamp;
    private String time;
}
