package com.aip.platform.agent.runtime;

import com.aip.platform.llm.client.LlmMessage;
import com.aip.platform.llm.client.LlmResponse;
import com.aip.platform.llm.client.LlmToolCall;
import com.aip.platform.llm.client.ToolSpec;
import com.aip.platform.llm.entity.LlmModel;
import com.aip.platform.tools.core.ToolHandle;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;

/**
 * 原生 function calling 策略（7.2，tool-calling spec: Standard function calling）
 *
 * <p>调用发送 OpenAI 标准 {@code tools} 数组；响应带 {@code tool_calls} 时按
 * {@code function.name} + 解析后的 {@code function.arguments} 生成调用；
 * 回灌用 {@code assistant.tool_calls} + 每个调用一条 {@code role=tool}
 * 消息（携带一致 {@code tool_call_id}）。</p>
 */
@Slf4j
@RequiredArgsConstructor
public class NativeToolCallStrategy implements ToolCallStrategy {

    private final com.aip.platform.llm.client.LlmClient llmClient;

    @Override
    public boolean nativeMode() {
        return true;
    }

    @Override
    public LlmResponse chat(LlmModel model, List<LlmMessage> messages, List<ToolHandle> tools,
                            Double temperature, Integer maxTokens, String bizType, String bizId) {
        List<ToolSpec> specs = tools == null || tools.isEmpty() ? null : toSpecs(tools);
        return llmClient.chat(model, messages, specs, temperature, maxTokens, bizType, bizId);
    }

    @Override
    public List<AgentToolCall> parseToolCalls(LlmResponse response) {
        List<AgentToolCall> calls = new ArrayList<>();
        if (response == null || !response.hasToolCalls()) {
            return calls;
        }
        for (LlmToolCall tc : response.getToolCalls()) {
            if (tc == null || tc.getName() == null || tc.getName().isBlank()) {
                continue;
            }
            String args = tc.getArguments();
            if (args == null || args.isBlank()) {
                args = "{}";
            }
            calls.add(new AgentToolCall(tc.getId(), tc.getName().trim(), args));
        }
        return calls;
    }

    @Override
    public void appendToolResults(List<LlmMessage> messages, LlmResponse lastResponse,
                                  List<AgentToolResult> results) {
        // 1. 回灌模型上一轮的调用意图（assistant.tool_calls 原样回放，content 保持响应原文）
        List<LlmToolCall> requested = lastResponse == null ? null : lastResponse.getToolCalls();
        if (requested != null && !requested.isEmpty()) {
            LlmMessage intent = LlmMessage.assistantToolCalls(requested);
            messages.add(intent);
        } else if (lastResponse != null && lastResponse.getContent() != null) {
            messages.add(LlmMessage.assistant(lastResponse.getContent()));
        }
        // 2. 每个结果一条 tool 消息（tool_call_id 与请求一致，spec: Tool call id echoed back）
        for (AgentToolResult result : results) {
            String callId = result.getCallId() == null ? "" : result.getCallId();
            messages.add(LlmMessage.tool(callId, result.feedbackContent()));
        }
    }

    @Override
    public String enhanceSystemPrompt(String systemPrompt, List<ToolHandle> tools) {
        return systemPrompt; // native 模式协议自带工具清单，无需提示词增强
    }

    private List<ToolSpec> toSpecs(List<ToolHandle> tools) {
        List<ToolSpec> specs = new ArrayList<>(tools.size());
        for (ToolHandle tool : tools) {
            specs.add(ToolSpec.of(tool.name(), tool.description(), tool.jsonSchema()));
        }
        return specs;
    }
}
