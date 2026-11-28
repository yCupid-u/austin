package com.xingxing.austin.agent.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.xingxing.austin.agent.config.AgentProperties;
import lombok.extern.slf4j.Slf4j;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
public class AgentLlmClient {

    private static final MediaType JSON_MEDIA_TYPE = MediaType.parse("application/json; charset=utf-8");
    private final AgentProperties properties;
    private final OkHttpClient client;

    public AgentLlmClient(AgentProperties properties) {
        this.properties = properties;
        AgentProperties.Llm llm = properties.getLlm();
        this.client = new OkHttpClient.Builder()
                .connectTimeout(llm.getConnectTimeoutSeconds(), TimeUnit.SECONDS)
                .readTimeout(llm.getReadTimeoutSeconds(), TimeUnit.SECONDS)
                .callTimeout(llm.getConnectTimeoutSeconds() + llm.getReadTimeoutSeconds(),
                        TimeUnit.SECONDS)
                .build();
    }

    public String enhance(String question, String deterministicDiagnosis) {
        AgentProperties.Llm llm = properties.getLlm();
        if (!properties.isEnabled() || !llm.isEnabled() || llm.getApiKey() == null
                || llm.getApiKey().trim().isEmpty()) {
            return null;
        }

        JSONObject system = new JSONObject();
        system.put("role", "system");
        system.put("content", "你是 Austin 消息推送中台诊断助手。只能基于系统提供的确定性诊断事实回答，"
                + "不得编造不存在的日志、MQ 状态、渠道回执或错误码。回答应简洁，包含当前阶段、结论和建议。");

        JSONObject user = new JSONObject();
        user.put("role", "user");
        user.put("content", "用户问题：\n" + question + "\n\n确定性诊断事实：\n" + deterministicDiagnosis);

        JSONObject payload = new JSONObject();
        payload.put("model", llm.getModel());
        payload.put("temperature", 0.1);
        payload.put("messages", Arrays.asList(system, user));

        Request request = new Request.Builder()
                .url(llm.getBaseUrl())
                .header("Authorization", "Bearer " + llm.getApiKey())
                .post(RequestBody.create(JSON_MEDIA_TYPE, payload.toJSONString()))
                .build();

        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                log.warn("Agent LLM request failed, status={}", response.code());
                return null;
            }
            JSONObject body = JSON.parseObject(response.body().string());
            JSONArray choices = body.getJSONArray("choices");
            if (choices == null || choices.isEmpty()) {
                return null;
            }
            return choices.getJSONObject(0).getJSONObject("message").getString("content");
        } catch (Exception exception) {
            log.warn("Agent LLM enhancement is unavailable, falling back to deterministic answer", exception);
            return null;
        }
    }
}
