package com.aip.platform.llm.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 流式工具调用分片累积器（5.3，design D5）
 *
 * <p>OpenAI 流式协议的 {@code delta.tool_calls[]} 按 index 分片下发：
 * 首片含 {@code id} 与 {@code function.name}，后续片只带 {@code function.arguments}
 * 的增量片段。本类按 index 聚合：同一调用 id/name 只记首见值，arguments 逐片拼接。</p>
 *
 * <p>{@link #accept(String, ObjectMapper)} 返回 true 表示该 SSE data 块含工具调用分片
 * （调用方跳过文本提取）；流结束调用 {@link #complete()} 取聚合结果（无分片返回 null）。</p>
 */
@Slf4j
public class ToolCallAccumulator {

    /** 按 index 聚合中的调用（index 升序即请求顺序） */
    private final Map<Integer, PendingCall> calls = new TreeMap<>();

    private boolean sawToolCalls = false;

    private static class PendingCall {
        String id;
        String name;
        final StringBuilder arguments = new StringBuilder();
    }

    /**
     * 消费一个 SSE data 块
     *
     * @return true = 该块含 delta.tool_calls（含空数组占位），调用方不再提取文本
     */
    public boolean accept(String data, ObjectMapper objectMapper) {
        try {
            JsonNode node = objectMapper.readTree(data);
            JsonNode choices = node.path("choices");
            if (!choices.isArray() || choices.isEmpty()) {
                return false;
            }
            JsonNode delta = choices.get(0).path("delta");
            JsonNode toolCalls = delta.path("tool_calls");
            if (!toolCalls.isArray()) {
                return false;
            }
            for (JsonNode callNode : toolCalls) {
                sawToolCalls = true;
                int index = callNode.path("index").asInt(0);
                PendingCall pending = calls.computeIfAbsent(index, k -> new PendingCall());
                if (pending.id == null && callNode.hasNonNull("id")) {
                    pending.id = callNode.get("id").asText();
                }
                JsonNode fn = callNode.path("function");
                if (pending.name == null && fn.hasNonNull("name")) {
                    pending.name = fn.get("name").asText();
                }
                if (fn.hasNonNull("arguments")) {
                    pending.arguments.append(fn.get("arguments").asText());
                }
            }
            return sawToolCalls;
        } catch (Exception e) {
            // 心跳包或非 JSON 行，忽略（与 extractDelta 同语义）
            return false;
        }
    }

    /**
     * 流结束：聚合出完整调用列表
     *
     * @return 无任何工具分片时返回 null；有分片时返回按 index 升序的调用
     * （name 为空的分片丢弃，协议异常容错）
     */
    public List<LlmToolCall> complete() {
        if (calls.isEmpty()) {
            return null;
        }
        List<LlmToolCall> result = new ArrayList<>(calls.size());
        for (PendingCall pending : calls.values()) {
            if (pending.name == null || pending.name.isEmpty()) {
                log.debug("丢弃无名称的 tool_call 分片（协议异常）index");
                continue;
            }
            result.add(LlmToolCall.of(pending.id, pending.name, pending.arguments.toString()));
        }
        return result.isEmpty() ? null : result;
    }

    /** 是否见到过任何 tool_calls 分片（诊断用） */
    public boolean sawToolCalls() {
        return sawToolCalls;
    }
}
