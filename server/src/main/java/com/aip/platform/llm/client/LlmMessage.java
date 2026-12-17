package com.aip.platform.llm.client;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 对话消息（5.1）
 *
 * <p>角色与字段：</p>
 * <ul>
 *   <li>{@code system}：content（String）</li>
 *   <li>{@code user}：content（String 或多模态分片数组，{@link #userMultimodal}）</li>
 *   <li>{@code assistant}：content（String，可为空）+ toolCalls（请求工具调用时）</li>
 *   <li>{@code tool}：content（工具结果）+ toolCallId（对应 assistant.tool_calls[].id）</li>
 * </ul>
 *
 * <p>序列化规则见 {@link LlmClient#buildRequestBody}：字符串 content 照旧；多模态数组
 * 原样展开；assistant 消息带 tool_calls 时按 OpenAI 协议输出
 * {@code [{"id","type":"function","function":{"name","arguments"}}]}。</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LlmMessage implements Serializable {

    private static final long serialVersionUID = 1L;

    /** system / user / assistant / tool */
    public static final String ROLE_SYSTEM = "system";
    public static final String ROLE_USER = "user";
    public static final String ROLE_ASSISTANT = "assistant";
    public static final String ROLE_TOOL = "tool";

    /** 消息角色 */
    private String role;

    /** 消息内容：String（纯文本）、List（多模态分片） */
    private Object content;

    /** assistant 消息携带的工具调用（function calling 回灌协议） */
    private List<LlmToolCall> toolCalls;

    /** tool 消息对应的调用ID（tool_call_id） */
    private String toolCallId;

    public static LlmMessage system(String content) {
        return new LlmMessage(ROLE_SYSTEM, content, null, null);
    }

    public static LlmMessage user(String content) {
        return new LlmMessage(ROLE_USER, content, null, null);
    }

    public static LlmMessage assistant(String content) {
        return new LlmMessage(ROLE_ASSISTANT, content, null, null);
    }

    /** assistant 消息：请求工具调用（content 可为空串） */
    public static LlmMessage assistantToolCalls(List<LlmToolCall> toolCalls) {
        return new LlmMessage(ROLE_ASSISTANT, "", toolCalls, null);
    }

    /** tool 消息：工具执行结果（携带 tool_call_id 回灌） */
    public static LlmMessage tool(String toolCallId, String result) {
        return new LlmMessage(ROLE_TOOL, result == null ? "" : result, null, toolCallId);
    }

    /** 多模态用户消息：文本 + 图片 URL 列表（image_url 分片） */
    public static LlmMessage userMultimodal(String text, List<String> imageUrls) {
        List<Map<String, Object>> parts = new ArrayList<>();
        if (text != null && !text.isEmpty()) {
            parts.add(Map.of("type", "text", "text", text));
        }
        if (imageUrls != null) {
            for (String url : imageUrls) {
                if (url != null && !url.isBlank()) {
                    parts.add(Map.of("type", "image_url", "image_url", Map.of("url", url)));
                }
            }
        }
        return new LlmMessage(ROLE_USER, parts, null, null);
    }
}
