package com.aip.platform.agent.runtime;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.llm.client.LlmMessage;
import com.aip.platform.llm.client.LlmResponse;
import com.aip.platform.llm.entity.LlmModel;
import com.aip.platform.tools.core.ToolHandle;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 提示词降级策略（7.2，tool-calling spec: Prompt-based fallback）
 *
 * <p>模型未标记 {@code support_tool} 时使用：系统提示词追加工具清单与
 * ```tool 代码块调用格式（协议与现有技能脚本约定完全一致，spec:
 * Fallback protocol compatibility）；从回复文本解析工具调用；结果以
 * {@code role=user} 文本回灌（现有做法）。</p>
 */
@Slf4j
@RequiredArgsConstructor
public class PromptToolCallStrategy implements ToolCallStrategy {

    /** 模型输出的脚本调用块：```tool {json} ```（与 AgentServiceImpl 原协议一致） */
    private static final Pattern TOOL_BLOCK =
            Pattern.compile("```tool\\s*\\r?\\n(.*?)```", Pattern.DOTALL);

    private final com.aip.platform.llm.client.LlmClient llmClient;
    private final ObjectMapper objectMapper;

    @Override
    public boolean nativeMode() {
        return false;
    }

    @Override
    public LlmResponse chat(LlmModel model, List<LlmMessage> messages, List<ToolHandle> tools,
                            Double temperature, Integer maxTokens, String bizType, String bizId) {
        // 降级策略不发送 tools 参数（spec: Unflagged model uses fallback）
        return llmClient.chat(model, messages, null, temperature, maxTokens, bizType, bizId);
    }

    @Override
    public List<AgentToolCall> parseToolCalls(LlmResponse response) {
        List<AgentToolCall> calls = new ArrayList<>();
        if (response == null || StrUtil.isBlank(response.getContent())) {
            return calls;
        }
        String text = response.getContent();
        // 1) 规范 ```tool 代码块
        Matcher m = TOOL_BLOCK.matcher(text);
        while (m.find()) {
            AgentToolCall call = parseToolJson(m.group(1));
            if (call != null) {
                calls.add(call);
            }
        }
        if (!calls.isEmpty()) {
            return calls;
        }
        // 2) 兜底：整段就是一个裸 JSON 调用指令
        String trimmed = text.trim();
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            AgentToolCall call = parseToolJson(trimmed);
            if (call != null) {
                calls.add(call);
            }
        }
        return calls;
    }

    @Override
    public void appendToolResults(List<LlmMessage> messages, LlmResponse lastResponse,
                                  List<AgentToolResult> results) {
        // 1. 模型调用意图按原文回放（降级协议靠文本语境）
        if (lastResponse != null && StrUtil.isNotBlank(lastResponse.getContent())) {
            messages.add(LlmMessage.assistant(lastResponse.getContent()));
        }
        // 2. 结果以 role=user 文本回灌（现有做法）
        StringBuilder feedback = new StringBuilder("工具执行结果如下：\n");
        for (AgentToolResult result : results) {
            feedback.append("\n[工具 ").append(result.getName()).append("]\n")
                    .append(result.feedbackContent()).append('\n');
        }
        feedback.append("\n（以上是工具真实执行的输出，请基于它回答用户；")
                .append("如还需调用其它工具，继续按之前的 ```tool 代码块格式输出。）");
        messages.add(LlmMessage.user(feedback.toString()));
    }

    @Override
    public String enhanceSystemPrompt(String systemPrompt, List<ToolHandle> tools) {
        if (tools == null || tools.isEmpty()) {
            return systemPrompt;
        }
        StringBuilder prompt = new StringBuilder(StrUtil.nullToEmpty(systemPrompt));
        prompt.append("\n\n你可以调用以下工具完成任务：\n");
        for (ToolHandle tool : tools) {
            prompt.append("- ").append(tool.name()).append("：").append(tool.description()).append('\n');
        }
        prompt.append("\n需要调用工具时，输出如下格式的代码块（一次一个工具）：\n")
                .append("```tool\n")
                .append("{\"tool\": \"工具名\", \"args\": {参数 JSON}}\n")
                .append("```\n")
                .append("调用后会收到工具结果，再基于结果继续回答或再次调用。")
                .append("不要在代码块外解释调用格式。");
        return prompt.toString();
    }

    /** 解析 {"tool":"T","args":{...}} 片段 */
    private AgentToolCall parseToolJson(String body) {
        if (StrUtil.isBlank(body)) {
            return null;
        }
        int start = body.indexOf('{');
        int end = body.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(body.substring(start, end + 1));
            String tool = node.path("tool").asText(null);
            if (StrUtil.isBlank(tool)) {
                return null;
            }
            JsonNode args = node.get("args");
            String argsJson = args == null || args.isNull() ? "{}" : objectMapper.writeValueAsString(args);
            return new AgentToolCall(null, tool.trim(), argsJson);
        } catch (Exception e) {
            log.debug("解析工具调用块失败: {}", e.getMessage());
            return null;
        }
    }
}
