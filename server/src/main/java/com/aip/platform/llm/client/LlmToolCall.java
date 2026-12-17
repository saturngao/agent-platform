package com.aip.platform.llm.client;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 模型请求的工具调用（function calling，5.2）
 *
 * <p>来自 OpenAI 兼容协议响应的 {@code choices[0].message.tool_calls[]} 元素：
 * {@code id}（回灌 tool 消息时的 tool_call_id）、{@code function.name}、
 * {@code function.arguments}（JSON 字符串，流式时按 index 分片累积）。</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LlmToolCall implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 调用ID（回灌时 tool 消息的 tool_call_id） */
    private String id;

    /** 工具名（已清洗，执行侧经 originalRef 映射回来源） */
    private String name;

    /** 参数 JSON 字符串（可能为空串） */
    private String arguments;

    /** OpenAI 协议 type 字段，恒为 function */
    public static final String TYPE_FUNCTION = "function";

    public static LlmToolCall of(String id, String name, String arguments) {
        return LlmToolCall.builder().id(id).name(name).arguments(arguments == null ? "" : arguments).build();
    }
}
