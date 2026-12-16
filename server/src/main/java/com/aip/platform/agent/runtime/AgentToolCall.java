package com.aip.platform.agent.runtime;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 一次模型发起的工具调用（两种策略的统一抽象，D5）
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AgentToolCall {

    /** 调用ID（native function calling 的 tool_call_id；提示词方式为空） */
    private String callId;

    /** 工具名（已清洗，与 ToolHandle.name 匹配） */
    private String name;

    /** 入参 JSON 原文 */
    private String argsJson;
}
