package com.xingxing.austin.agent.service;

import com.xingxing.austin.agent.domain.AgentDiagnosis;
import com.xingxing.austin.agent.domain.AgentTimelineItem;
import com.xingxing.austin.common.domain.SimpleAnchorInfo;
import com.xingxing.austin.service.api.domain.TraceResponse;
import com.xingxing.austin.service.api.service.TraceService;
import org.springframework.stereotype.Service;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class MessageDiagnosisService {

    private static final Map<Integer, StateDefinition> STATES = new HashMap<>();

    static {
        STATES.put(10, new StateDefinition("RECEIVED", "消息已被消费端接收"));
        STATES.put(20, new StateDefinition("DISCARDED", "消息被业务规则丢弃"));
        STATES.put(22, new StateDefinition("NIGHT_SHIELD", "消息命中夜间屏蔽，本次不会继续发送"));
        STATES.put(24, new StateDefinition("NIGHT_SHIELD_DELAYED", "消息命中夜间屏蔽，已等待次日发送"));
        STATES.put(30, new StateDefinition("CONTENT_DEDUPLICATED", "消息命中内容去重"));
        STATES.put(40, new StateDefinition("FREQUENCY_DEDUPLICATED", "消息命中频次去重"));
        STATES.put(50, new StateDefinition("WHITE_LIST_FILTERED", "接收人未通过非生产环境白名单"));
        STATES.put(60, new StateDefinition("CHANNEL_ACCEPTED", "平台调用渠道接口成功"));
        STATES.put(64, new StateDefinition("CLICKED", "接收人已点击消息"));
        STATES.put(70, new StateDefinition("CHANNEL_FAILED", "平台调用渠道接口失败"));
    }

    private final TraceService traceService;

    public MessageDiagnosisService(TraceService traceService) {
        this.traceService = traceService;
    }

    public AgentDiagnosis diagnose(String messageId) {
        TraceResponse response = traceService.traceByMessageId(messageId);
        List<SimpleAnchorInfo> anchors = response == null ? null : response.getData();
        if (anchors == null || anchors.isEmpty()) {
            List<String> suggestions = new ArrayList<>();
            suggestions.add("确认 messageId 是否正确");
            suggestions.add("当前在线链路通常只保留最近 72 小时，请确认发送时间");
            suggestions.add("检查调用方是否真正收到 Austin 返回的 messageId");
            return AgentDiagnosis.builder()
                    .messageId(messageId)
                    .currentStage("NOT_FOUND")
                    .conclusion("没有查到这条消息的在线链路记录。平台可能未收到请求、messageId 不正确，或追踪数据已经过期。")
                    .confidence("UNKNOWN")
                    .evidence(new ArrayList<>())
                    .suggestions(suggestions)
                    .timeline(new ArrayList<>())
                    .build();
        }

        anchors.sort(Comparator.comparingLong(SimpleAnchorInfo::getTimestamp));
        List<AgentTimelineItem> timeline = new ArrayList<>();
        List<String> evidence = new ArrayList<>();
        SimpleDateFormat formatter = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

        for (SimpleAnchorInfo anchor : anchors) {
            StateDefinition definition = STATES.getOrDefault(anchor.getState(),
                    new StateDefinition("STATE_" + anchor.getState(), "未识别的渠道或扩展状态"));
            String time = formatter.format(new Date(anchor.getTimestamp()));
            timeline.add(AgentTimelineItem.builder()
                    .state(anchor.getState())
                    .stateName(definition.name)
                    .description(definition.description)
                    .businessId(anchor.getBusinessId())
                    .timestamp(anchor.getTimestamp())
                    .time(time)
                    .build());
            evidence.add(time + " - " + definition.name + " - " + definition.description);
        }

        AgentTimelineItem last = timeline.get(timeline.size() - 1);
        List<String> suggestions = suggestionsFor(last.getState());
        return AgentDiagnosis.builder()
                .messageId(messageId)
                .currentStage(last.getStateName())
                .conclusion(conclusionFor(last.getState()))
                .confidence(STATES.containsKey(last.getState()) ? "CONFIRMED" : "UNKNOWN")
                .evidence(evidence)
                .suggestions(suggestions)
                .timeline(timeline)
                .build();
    }

    private String conclusionFor(Integer state) {
        switch (state) {
            case 20:
                return "消息在消费者处理阶段被主动丢弃，没有进入渠道发送。";
            case 22:
                return "消息命中夜间屏蔽策略，本次不会发送。";
            case 24:
                return "消息命中夜间屏蔽策略，当前处于延迟发送状态。";
            case 30:
                return "消息因短时间内存在相同内容而被去重，没有调用发送渠道。";
            case 40:
                return "消息因接收人短时间内接收频次过高而被去重。";
            case 50:
                return "消息被环境白名单过滤，没有调用发送渠道。";
            case 60:
                return "Austin 已成功调用发送渠道。该状态代表渠道已受理，不一定代表终端最终送达。";
            case 64:
                return "消息已经发送，并产生了用户点击事件。";
            case 70:
                return "Austin 调用发送渠道失败，需要结合渠道日志和供应商错误码继续排查。";
            case 10:
                return "消息已经被消费端接收，但暂未发现后续规则处理或渠道发送事件。";
            default:
                return "已找到消息链路，但最后状态不在当前诊断规则中。";
        }
    }

    private List<String> suggestionsFor(Integer state) {
        List<String> suggestions = new ArrayList<>();
        switch (state) {
            case 10:
                suggestions.add("检查 handler 消费线程池是否阻塞或进程是否重启");
                suggestions.add("按 messageId 检索 handler 日志");
                break;
            case 20:
                suggestions.add("检查模板是否被停止、删除或命中丢弃规则");
                break;
            case 22:
            case 24:
                suggestions.add("检查模板夜间屏蔽配置和期望发送时间");
                break;
            case 30:
            case 40:
                suggestions.add("检查模板去重时间窗口和同一接收人的历史消息");
                break;
            case 50:
                suggestions.add("检查当前环境白名单及接收人配置");
                break;
            case 60:
                suggestions.add("查询第三方渠道回执，确认最终送达状态");
                break;
            case 70:
                suggestions.add("查询渠道 Handler 日志和供应商错误码");
                suggestions.add("检查渠道账号、余额、签名、模板和 Token");
                break;
            default:
                suggestions.add("按 messageId 和 businessId 检索完整日志");
        }
        return suggestions;
    }

    private static class StateDefinition {
        private final String name;
        private final String description;

        private StateDefinition(String name, String description) {
            this.name = name;
            this.description = description;
        }
    }
}
