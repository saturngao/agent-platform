package com.aip.platform.agent.runtime;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.llm.client.LlmMessage;
import com.aip.platform.llm.client.LlmResponse;
import com.aip.platform.llm.entity.LlmModel;
import com.aip.platform.tools.core.ToolHandle;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;

/**
 * 智能体自主循环（7.1/7.3，orchestration spec: Chat mode agentic loop）
 *
 * <p>核心循环不依赖 Spring 事务：模型决定是否调用工具 → 执行 → 结果回灌 →
 * 再调用，直到给出最终答案或达到轮数上限（上限后追加"不要再调用工具"指令
 * 强制收口，spec: Tool round limit reached）。幻觉工具与参数校验失败不执行，
 * 错误信息作为工具结果回灌由模型修正；工具结果按上限截断并标记。</p>
 *
 * <p>流式入口 {@link #runStream}（7.7）：native 模式每轮流式调用（工具阶段
 * 不推文本），降级模式非流式循环后答案分片重放。</p>
 */
@Slf4j
public class AgentRuntime {

    /** 工具结果回灌最大字符数（spec: Tool call result size limit） */
    static final int TOOL_RESULT_MAX_CHARS = 6000;

    /** 降级链路重放最终答案的分片长度 */
    private static final int ANSWER_REPLAY_CHUNK = 24;

    private final com.aip.platform.llm.client.LlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final int maxToolRounds;

    public AgentRuntime(com.aip.platform.llm.client.LlmClient llmClient, ObjectMapper objectMapper,
                        int maxToolRounds) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.maxToolRounds = maxToolRounds > 0 ? maxToolRounds : 3;
    }

    /**
     * 运行一轮智能体循环
     *
     * @param snapshot 智能体快照（发布版）
     * @param model 已加载的模型
     * @param messages 初始消息（系统提示词 + 历史与用户消息；方法内会追加回灌消息）
     * @param tools 可执行工具（空时退化为单次调用，行为与现有单次对话一致）
     * @param strategy 工具调用策略（按模型 support_tool 标记选择）
     * @param listener 事件回调（可空）
     * @return 运行结果（成功含最终答案与工具记录）
     */
    public AgentRunResult run(AgentSnapshot snapshot, LlmModel model, List<LlmMessage> messages,
                              List<ToolHandle> tools, ToolCallStrategy strategy,
                              AgentEventListener listener) {
        long start = System.currentTimeMillis();
        String bizId = String.valueOf(snapshot.getAgentId());
        int totalTokens = 0;
        int totalCost = 0;
        AgentRunResult result = new AgentRunResult();
        result.setModelName(model == null ? null : model.getModelName());

        try {
            // 降级策略：系统提示词追加工具清单（native 原样返回）
            if (tools != null && !tools.isEmpty()) {
                enhanceSystemPrompt(messages, strategy, tools);
            }

            for (int round = 0; round < maxToolRounds; round++) {
                LlmResponse resp = strategy.chat(model, messages, tools,
                        snapshot.getTemperature(), snapshot.getMaxTokens(),
                        com.aip.platform.common.Constants.BizType.AGENT, bizId);
                if (resp == null) {
                    return AgentRunResult.fail("大模型未返回任何内容",
                            (int) (System.currentTimeMillis() - start));
                }
                totalTokens += resp.getTotalTokens() == null ? 0 : resp.getTotalTokens();
                totalCost += resp.getCostMs() == null ? 0 : resp.getCostMs();
                if (!resp.isSuccess()) {
                    return failWith(result, resp.getErrorMsg(), totalTokens, totalCost, start);
                }

                List<AgentToolCall> calls = strategy.parseToolCalls(resp);
                if (calls.isEmpty()) {
                    // 最终答案
                    return okWith(result, resp.getContent(), totalTokens, totalCost, start);
                }

                // 执行本轮工具调用（顺序执行，spec: Multiple tool calls in sequence）
                List<AgentToolResult> toolResults = new ArrayList<>();
                for (AgentToolCall call : calls) {
                    AgentToolResult toolResult = executeTool(call, tools, listener);
                    toolResults.add(toolResult);
                    recordToolCall(result, toolResult);
                }
                // 回灌模型调用意图 + 工具结果（失败原因同样回灌，spec: Tool execution error is fed back）
                strategy.appendToolResults(messages, resp, toolResults);
            }

            // 轮数用尽：强制收口（不再执行新工具，spec: Tool round limit reached）
            messages.add(LlmMessage.user("已达到工具调用次数上限，不要再调用工具，"
                    + "请直接基于已有结果给出最终答案。"));
            LlmResponse resp = strategy.chat(model, messages, null,
                    snapshot.getTemperature(), snapshot.getMaxTokens(),
                    com.aip.platform.common.Constants.BizType.AGENT, bizId);
            if (resp == null) {
                return failWith(result, "大模型未返回任何内容", totalTokens, totalCost, start);
            }
            totalTokens += resp.getTotalTokens() == null ? 0 : resp.getTotalTokens();
            totalCost += resp.getCostMs() == null ? 0 : resp.getCostMs();
            if (!resp.isSuccess()) {
                return failWith(result, resp.getErrorMsg(), totalTokens, totalCost, start);
            }
            return okWith(result, resp.getContent(), totalTokens, totalCost, start);
        } catch (Exception e) {
            log.error("智能体循环异常 agentId={}: {}", snapshot.getAgentId(), e.getMessage());
            if (listener != null) {
                listener.onError(e.getMessage());
            }
            return failWith(result, e.getMessage(), totalTokens, totalCost, start);
        }
    }

    /**
     * 运行一轮智能体循环（流式，7.7，spec: Streaming reply）
     *
     * <p>native 策略：每轮模型调用用 {@code LlmClient.stream(tools)}（5.3 机制：
     * 若模型本轮请求工具，流末端携带 {@code [TOOL_CALLS]} 标记的完整 JSON，
     * 不输出文本）——工具阶段不推文本，只有最终答案阶段推 {@code onTextDelta}。
     * 降级策略：模型不支持流式函数调用，走非流式循环，最终答案分片重放
     * （行为一致，仅失去增量效果）。</p>
     *
     * @param listener 事件回调（流式链路必传）
     * @return 运行结果（成功含完整最终答案，供 Runner 落库）
     */
    public AgentRunResult runStream(AgentSnapshot snapshot, LlmModel model, List<LlmMessage> messages,
                                    List<ToolHandle> tools, ToolCallStrategy strategy,
                                    AgentEventListener listener) {
        long start = System.currentTimeMillis();
        String bizId = String.valueOf(snapshot.getAgentId());
        boolean streaming = strategy != null && strategy.nativeMode()
                && supportsStream(model) && llmClient != null;
        if (!streaming) {
            // 降级：先按非流式跑完循环，再把最终答案分片重放（spec: 行为一致）
            AgentRunResult result = run(snapshot, model, messages, tools, strategy, listener);
            if (result.isSuccess() && listener != null) {
                replayAnswerAsDeltas(result.getAnswer(), listener);
            }
            return result;
        }

        int totalTokens = 0;
        int totalCost = 0;
        AgentRunResult result = new AgentRunResult();
        result.setModelName(model == null ? null : model.getModelName());
        StringBuilder answer = new StringBuilder();
        try {
            if (tools != null && !tools.isEmpty()) {
                enhanceSystemPrompt(messages, strategy, tools);
            }

            for (int round = 0; round < maxToolRounds; round++) {
                LlmResponse resp = streamOneRound(model, messages, tools, snapshot,
                        strategy, bizId, answer, listener);
                if (resp == null) {
                    return failWith(result, "大模型未返回任何内容", totalTokens, totalCost, start);
                }
                totalTokens += resp.getTotalTokens() == null ? 0 : resp.getTotalTokens();
                totalCost += resp.getCostMs() == null ? 0 : resp.getCostMs();
                if (!resp.isSuccess()) {
                    return failWith(result, resp.getErrorMsg(), totalTokens, totalCost, start);
                }

                List<AgentToolCall> calls = strategy.parseToolCalls(resp);
                if (calls.isEmpty()) {
                    // 最终答案：answer 已在流式回调中逐段推给 listener
                    return okWith(result, answer.toString(), totalTokens, totalCost, start);
                }

                // 工具阶段：非流式执行（结果完整 JSON 才能回灌）
                List<AgentToolResult> toolResults = new ArrayList<>();
                for (AgentToolCall call : calls) {
                    AgentToolResult toolResult = executeTool(call, tools, listener);
                    toolResults.add(toolResult);
                    recordToolCall(result, toolResult);
                }
                strategy.appendToolResults(messages, resp, toolResults);
            }

            // 轮数用尽：非流式收口（此轮不再允许工具）
            messages.add(LlmMessage.user("已达到工具调用次数上限，不要再调用工具，"
                    + "请直接基于已有结果给出最终答案。"));
            LlmResponse resp = strategy.chat(model, messages, null,
                    snapshot.getTemperature(), snapshot.getMaxTokens(),
                    com.aip.platform.common.Constants.BizType.AGENT, bizId);
            if (resp == null) {
                return failWith(result, "大模型未返回任何内容", totalTokens, totalCost, start);
            }
            totalTokens += resp.getTotalTokens() == null ? 0 : resp.getTotalTokens();
            totalCost += resp.getCostMs() == null ? 0 : resp.getCostMs();
            if (!resp.isSuccess()) {
                return failWith(result, resp.getErrorMsg(), totalTokens, totalCost, start);
            }
            if (listener != null) {
                replayAnswerAsDeltas(resp.getContent(), listener);
            }
            return okWith(result, resp.getContent(), totalTokens, totalCost, start);
        } catch (Exception e) {
            log.error("智能体流式循环异常 agentId={}: {}", snapshot.getAgentId(), e.getMessage());
            if (listener != null) {
                listener.onError(e.getMessage());
            }
            return failWith(result, e.getMessage(), totalTokens, totalCost, start);
        }
    }

    /** native 流式一轮：消耗 stream，累积答案文本，返回本轮响应（含解析后的 tool_calls） */
    private LlmResponse streamOneRound(LlmModel model, List<LlmMessage> messages,
                                       List<ToolHandle> tools, AgentSnapshot snapshot,
                                       ToolCallStrategy strategy, String bizId,
                                       StringBuilder answer, AgentEventListener listener) {
        List<com.aip.platform.llm.client.ToolSpec> specs =
                tools == null || tools.isEmpty() ? null : toSpecs(strategy, tools);
        java.util.concurrent.atomic.AtomicReference<LlmResponse> outcome = new java.util.concurrent.atomic.AtomicReference<>();
        llmClient.stream(model, messages, specs, snapshot.getTemperature(),
                snapshot.getMaxTokens(), com.aip.platform.common.Constants.BizType.AGENT, bizId)
                .doOnNext(chunk -> {
                    if (chunk == null || chunk.isEmpty()) {
                        return;
                    }
                    if (chunk.startsWith(com.aip.platform.llm.client.LlmClient.TOOL_CALLS_MARKER)) {
                        // 工具调用阶段：解析完整 JSON 转非流式响应形态
                        try {
                            List<com.aip.platform.llm.client.LlmToolCall> calls =
                                    objectMapper.readValue(chunk.substring(
                                                    com.aip.platform.llm.client.LlmClient.TOOL_CALLS_MARKER.length()),
                                            objectMapper.getTypeFactory().constructCollectionType(
                                                    java.util.List.class, com.aip.platform.llm.client.LlmToolCall.class));
                            LlmResponse resp = LlmResponse.builder()
                                    .success(true).content("").toolCalls(calls)
                                    .finishReason("tool_calls").build();
                            outcome.set(resp);
                        } catch (Exception e) {
                            log.warn("解析流式工具调用失败：{}", e.getMessage());
                        }
                        return;
                    }
                    // 最终答案阶段：直接推增量
                    answer.append(chunk);
                    if (listener != null) {
                        listener.onTextDelta(chunk);
                    }
                })
                .blockLast();
        return outcome.get() != null ? outcome.get() : LlmResponse.ok(answer.toString());
    }

    /** 降级链路把最终答案按片段重放，保持流式契约（最终答案阶段有增量事件） */
    private void replayAnswerAsDeltas(String answer, AgentEventListener listener) {
        String text = answer == null ? "" : answer;
        for (int i = 0; i < text.length(); i += ANSWER_REPLAY_CHUNK) {
            listener.onTextDelta(text.substring(i, Math.min(i + ANSWER_REPLAY_CHUNK, text.length())));
        }
    }

    /** 模型是否支持流式（native 策略下每轮流式） */
    private boolean supportsStream(LlmModel model) {
        return model == null || model.getSupportStream() == null || model.getSupportStream() != 0;
    }

    /** ToolHandle → ToolSpec（native 发送） */
    private List<com.aip.platform.llm.client.ToolSpec> toSpecs(ToolCallStrategy strategy,
                                                               List<ToolHandle> tools) {
        List<com.aip.platform.llm.client.ToolSpec> specs = new ArrayList<>(tools.size());
        for (ToolHandle tool : tools) {
            specs.add(com.aip.platform.llm.client.ToolSpec.of(
                    tool.name(), tool.description(), tool.jsonSchema()));
        }
        return specs;
    }

    /** 降级策略在消息列表头部增强系统提示词（含工具清单） */
    private void enhanceSystemPrompt(List<LlmMessage> messages, ToolCallStrategy strategy,
                                     List<ToolHandle> tools) {
        if (messages == null || messages.isEmpty()) {
            return;
        }
        LlmMessage first = messages.get(0);
        if (!LlmMessage.ROLE_SYSTEM.equals(first.getRole())) {
            return;
        }
        String content = first.getContent() == null ? "" : String.valueOf(first.getContent());
        String enhanced = strategy.enhanceSystemPrompt(content, tools);
        if (!java.util.Objects.equals(enhanced, content)) {
            first.setContent(enhanced);
        }
    }

    /**
     * 执行单个工具调用：幻觉工具 / 参数校验失败不执行，错误作为结果回灌
     */
    private AgentToolResult executeTool(AgentToolCall call, List<ToolHandle> tools,
                                        AgentEventListener listener) {
        AgentToolResult result = new AgentToolResult(call.getCallId(), call.getName());
        result.setArgsJson(call.getArgsJson());
        if (listener != null) {
            listener.onToolStart(call.getName(), call.getArgsJson());
        }
        long start = System.currentTimeMillis();

        // 1. 幻觉工具（spec: Unknown tool name）
        ToolHandle tool = findTool(tools, call.getName());
        if (tool == null) {
            result.setSuccess(false);
            result.setErrorMsg("工具 " + call.getName() + " 不存在，请从可用工具列表中选择");
        } else {
            // 2. required 参数校验（spec: Invalid tool arguments）
            String validateError = validateRequired(call.getArgsJson(), tool.jsonSchema());
            if (validateError != null) {
                result.setSuccess(false);
                result.setErrorMsg(validateError);
            } else {
                try {
                    String output = tool.execute(StrUtil.blankToDefault(call.getArgsJson(), "{}"));
                    applyResult(result, output);
                } catch (Exception e) {
                    // 工具业务失败：原因回灌（spec: Tool execution error is fed back）
                    result.setSuccess(false);
                    result.setErrorMsg(StrUtil.nullToDefault(e.getMessage(), "工具执行异常"));
                }
            }
        }
        result.setCostMs(System.currentTimeMillis() - start);
        if (listener != null) {
            listener.onToolEnd(call.getName(), result);
        }
        return result;
    }

    /** 成功结果：按上限截断并标记（spec: Tool call result size limit） */
    private void applyResult(AgentToolResult result, String output) {
        String text = output == null ? "" : output;
        result.setSuccess(true);
        if (text.length() > TOOL_RESULT_MAX_CHARS) {
            result.setResultJson(text.substring(0, TOOL_RESULT_MAX_CHARS)
                    + "\n…（工具结果已截断，原始长度 " + text.length() + " 字符）");
            result.setTruncated(true);
        } else {
            result.setResultJson(text);
        }
    }

    /** 按 JSON Schema 的 required 数组校验入参（无 Schema 或非法 JSON 时跳过校验） */
    private String validateRequired(String argsJson, String jsonSchema) {
        if (StrUtil.isBlank(jsonSchema)) {
            return null;
        }
        try {
            JsonNode schema = objectMapper.readTree(jsonSchema);
            JsonNode required = schema.get("required");
            if (required == null || !required.isArray() || required.isEmpty()) {
                return null;
            }
            JsonNode args = objectMapper.readTree(StrUtil.blankToDefault(argsJson, "{}"));
            for (JsonNode field : required) {
                String name = field.asText("");
                if (!name.isEmpty() && args.path(name).isMissingNode()) {
                    return "参数 " + name + " 必填（工具未被执行）";
                }
            }
            return null;
        } catch (Exception e) {
            // Schema/入参无法解析时不拦截，交给工具自身报错
            return null;
        }
    }

    private ToolHandle findTool(List<ToolHandle> tools, String name) {
        if (tools == null || name == null) {
            return null;
        }
        for (ToolHandle tool : tools) {
            if (name.equals(tool.name())) {
                return tool;
            }
        }
        return null;
    }

    private void recordToolCall(AgentRunResult result, AgentToolResult toolResult) {
        result.getToolRecords().add(new AgentRunResult.AgentToolRecord(
                toolResult.getName(),
                toolResult.getArgsJson(),
                toolResult.isSuccess() ? toolResult.getResultJson() : null,
                toolResult.isSuccess(),
                toolResult.getErrorMsg(),
                toolResult.getCostMs()));
    }

    private AgentRunResult okWith(AgentRunResult result, String answer, int tokens,
                                  int cost, long start) {
        result.setSuccess(true);
        result.setAnswer(answer == null ? "" : answer);
        result.setTotalTokens(tokens);
        result.setCostMs(cost + (int) (System.currentTimeMillis() - start - cost));
        return result;
    }

    private AgentRunResult failWith(AgentRunResult result, String errorMsg, int tokens,
                                    int cost, long start) {
        result.setSuccess(false);
        result.setErrorMsg(StrUtil.nullToDefault(errorMsg, "运行失败"));
        result.setTotalTokens(tokens);
        result.setCostMs(cost + (int) (System.currentTimeMillis() - start - cost));
        return result;
    }
}
