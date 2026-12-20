package com.aip.platform.agent.runtime;

import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 一次工具执行结果（执行失败也产生结果：错误原因作为内容回灌模型，由模型决定下一步）
 */
@Data
@NoArgsConstructor
public class AgentToolResult {

    private String callId;
    private String name;
    /** 模型给出的入参原文（记录用） */
    private String argsJson;
    /** 成功与否（决定回灌文案，不决定流程走向——失败也回灌） */
    private boolean success;
    /** 结果 JSON（已按上限截断并标记） */
    private String resultJson;
    private String errorMsg;
    private long costMs;
    /** 是否被截断 */
    private boolean truncated;

    public AgentToolResult(String callId, String name) {
        this.callId = callId;
        this.name = name;
    }

    /** 回灌给模型的文本内容：失败用错误原因，成功用结果 */
    public String feedbackContent() {
        return success ? resultJson : ("工具执行失败：" + errorMsg);
    }
}
