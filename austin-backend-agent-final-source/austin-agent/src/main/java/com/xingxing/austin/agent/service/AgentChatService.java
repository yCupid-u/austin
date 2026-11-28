package com.xingxing.austin.agent.service;

import com.xingxing.austin.agent.domain.AgentChatRequest;
import com.xingxing.austin.agent.domain.AgentChatResponse;
import com.xingxing.austin.agent.domain.AgentDiagnosis;
import org.springframework.stereotype.Service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class AgentChatService {

    private static final Pattern MESSAGE_ID_PATTERN =
            Pattern.compile("(?:messageId|message_id|消息ID|消息id)[：:=\\s]+([A-Za-z0-9_-]{8,128})",
                    Pattern.CASE_INSENSITIVE);

    private final MessageDiagnosisService diagnosisService;
    private final AgentLlmClient llmClient;

    public AgentChatService(MessageDiagnosisService diagnosisService, AgentLlmClient llmClient) {
        this.diagnosisService = diagnosisService;
        this.llmClient = llmClient;
    }

    public AgentChatResponse chat(AgentChatRequest request) {
        String messageId = normalize(request.getMessageId());
        if (messageId == null) {
            messageId = extractMessageId(request.getQuestion());
        }
        if (messageId == null) {
            return AgentChatResponse.builder()
                    .answer("请提供要排查的 messageId。你可以在“消息 ID”输入框填写，"
                            + "或者直接问：为什么 messageId: xxx 没有发送成功？")
                    .modelEnhanced(false)
                    .build();
        }

        AgentDiagnosis diagnosis = diagnosisService.diagnose(messageId);
        String deterministicAnswer = renderAnswer(diagnosis);
        String enhanced = llmClient.enhance(request.getQuestion(), deterministicAnswer);
        return AgentChatResponse.builder()
                .answer(enhanced == null ? deterministicAnswer : enhanced)
                .modelEnhanced(enhanced != null)
                .diagnosis(diagnosis)
                .build();
    }

    private String extractMessageId(String question) {
        if (question == null) {
            return null;
        }
        Matcher matcher = MESSAGE_ID_PATTERN.matcher(question);
        return matcher.find() ? normalize(matcher.group(1)) : null;
    }

    private String normalize(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        String normalized = value.trim();
        return normalized.length() > 128 ? null : normalized;
    }

    private String renderAnswer(AgentDiagnosis diagnosis) {
        StringBuilder builder = new StringBuilder();
        builder.append("消息 ").append(diagnosis.getMessageId())
                .append(" 当前阶段：").append(diagnosis.getCurrentStage()).append("。\n\n")
                .append(diagnosis.getConclusion());
        if (diagnosis.getEvidence() != null && !diagnosis.getEvidence().isEmpty()) {
            builder.append("\n\n确认依据：");
            for (int i = 0; i < diagnosis.getEvidence().size(); i++) {
                builder.append("\n").append(i + 1).append(". ").append(diagnosis.getEvidence().get(i));
            }
        }
        if (diagnosis.getSuggestions() != null && !diagnosis.getSuggestions().isEmpty()) {
            builder.append("\n\n建议：");
            for (int i = 0; i < diagnosis.getSuggestions().size(); i++) {
                builder.append("\n").append(i + 1).append(". ").append(diagnosis.getSuggestions().get(i));
            }
        }
        return builder.toString();
    }
}
