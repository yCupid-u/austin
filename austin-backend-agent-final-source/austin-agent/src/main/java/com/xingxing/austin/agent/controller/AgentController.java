package com.xingxing.austin.agent.controller;

import com.xingxing.austin.agent.domain.AgentChatRequest;
import com.xingxing.austin.agent.domain.AgentChatResponse;
import com.xingxing.austin.agent.service.AgentChatService;
import com.xingxing.austin.agent.service.AgentAuditService;
import com.xingxing.austin.agent.service.AgentRequestGuard;
import com.xingxing.austin.common.vo.BasicResultVO;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import javax.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Validated
@RestController
@RequestMapping("/agent")
@ConditionalOnProperty(prefix = "austin.agent", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class AgentController {

    private final AgentChatService chatService;
    private final AgentRequestGuard requestGuard;
    private final AgentAuditService auditService;

    public AgentController(AgentChatService chatService, AgentRequestGuard requestGuard,
                           AgentAuditService auditService) {
        this.chatService = chatService;
        this.requestGuard = requestGuard;
        this.auditService = auditService;
    }

    @PostMapping("/chat")
    public BasicResultVO<AgentChatResponse> chat(@Valid @RequestBody AgentChatRequest request,
                                                  HttpServletRequest servletRequest) {
        long start = System.currentTimeMillis();
        String requestId = headerOrDefault(servletRequest, "X-Request-Id",
                UUID.randomUUID().toString().replace("-", ""));
        String operatorHeader = servletRequest.getHeader("X-Operator-Id");
        String operatorId = operatorHeader == null || operatorHeader.trim().isEmpty()
                ? "anonymous" : operatorHeader.trim();
        String tenantId = headerOrDefault(servletRequest, "X-Tenant-Id", "default");
        String clientId = operatorId + "@" + clientAddress(servletRequest);
        requestGuard.check(servletRequest.getHeader("X-Agent-Api-Key"), operatorHeader, clientId);

        AgentChatResponse response = chatService.chat(request);
        long durationMs = System.currentTimeMillis() - start;
        response.setRequestId(requestId);
        response.setProcessedAt(Instant.now().toString());
        response.setDurationMs(durationMs);
        String messageId = response.getDiagnosis() == null
                ? request.getMessageId() : response.getDiagnosis().getMessageId();
        auditService.record(requestId, tenantId, operatorId, messageId, response, durationMs);
        return BasicResultVO.success(response);
    }

    @GetMapping("/health")
    public BasicResultVO<Map<String, Object>> health() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("module", "austin-agent");
        status.put("status", "UP");
        status.put("capability", "message-diagnosis");
        return BasicResultVO.success(status);
    }

    private String headerOrDefault(HttpServletRequest request, String name, String defaultValue) {
        String value = request.getHeader(name);
        return value == null || value.trim().isEmpty() ? defaultValue : value.trim();
    }

    private String clientAddress(HttpServletRequest request) {
        return request.getRemoteAddr();
    }
}
