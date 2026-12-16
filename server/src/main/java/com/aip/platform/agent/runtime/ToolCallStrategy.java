package com.aip.platform.agent.runtime;

import com.aip.platform.llm.client.LlmMessage;
import com.aip.platform.llm.client.LlmResponse;
import com.aip.platform.llm.entity.LlmModel;
import com.aip.platform.tools.core.ToolHandle;

import java.util.List;

/**
 * 工具调用策略（D5：native function calling 与提示词降级的统一抽象）
 *
 * <p>两种实现的输入输出统一为 {@code List<AgentToolCall>} / {@code List<AgentToolResult>}，
 * 由 {@code AgentRuntime} 按模型 {@code support_tool} 标记选择。</p>
 */
public interface ToolCallStrategy {

    /** 本策略是否为原生 function calling（决定是否发送 tools 参数） */
    boolean nativeMode();

    /**
     * 发起一轮模型调用（native 发送 tools，降级不发送）
     *
     * @param tools 可执行工具（为空时两种策略都退化为普通调用）
     */
    LlmResponse chat(LlmModel model, List<LlmMessage> messages, List<ToolHandle> tools,
                     Double temperature, Integer maxTokens, String bizType, String bizId);

    /** 从响应中解析工具调用；空列表表示该响应是最终答案 */
    List<AgentToolCall> parseToolCalls(LlmResponse response);

    /** 把模型上一轮的调用意图与本轮工具结果回灌进消息列表 */
    void appendToolResults(List<LlmMessage> messages, LlmResponse lastResponse,
                           List<AgentToolResult> results);

    /** 增强系统提示词（降级策略写入工具清单与调用格式；native 原样返回） */
    String enhanceSystemPrompt(String systemPrompt, List<ToolHandle> tools);
}
