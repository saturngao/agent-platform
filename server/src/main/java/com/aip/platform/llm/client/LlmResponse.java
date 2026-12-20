package com.aip.platform.llm.client;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 大模型调用结果（非流式）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LlmResponse implements Serializable {

    private static final long serialVersionUID = 1L;

    private boolean success;

    /** 生成的文本 */
    private String content;

    private Integer promptTokens;

    private Integer completionTokens;

    private Integer totalTokens;

    private Integer costMs;

    private String errorMsg;

    /** 原始响应（排查问题用，可能很长） */
    private String rawResponse;

    private String modelName;

    /** 结束原因（stop / tool_calls / length 等，5.2） */
    private String finishReason;

    /** 模型请求的工具调用（function calling，非空时视为工具阶段而非最终答案） */
    private java.util.List<LlmToolCall> toolCalls;

    public static LlmResponse fail(String errorMsg) {
        return LlmResponse.builder().success(false).errorMsg(errorMsg).content("").build();
    }

    public static LlmResponse ok(String content) {
        return LlmResponse.builder().success(true).content(content).build();
    }

    /** 是否为工具调用响应（有 tool_calls 时 Agent 循环先执行工具再回灌） */
    public boolean hasToolCalls() {
        return toolCalls != null && !toolCalls.isEmpty();
    }
}
