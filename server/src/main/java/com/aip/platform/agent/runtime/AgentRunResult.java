package com.aip.platform.agent.runtime;

import lombok.Data;

/**
 * 智能体一轮运行的结果（AgentRuntime 输出，ModeRunner 据此持久化消息）
 */
@Data
public class AgentRunResult {

    private boolean success;
    /** 最终答案文本（成功时有效） */
    private String answer;
    private String errorMsg;
    private int totalTokens;
    private int costMs;
    private String modelName;
    /** 本轮全部工具调用记录（供 agent_message.tool_calls_json / tool_results_json） */
    private java.util.List<AgentToolRecord> toolRecords = new java.util.ArrayList<>();

    public static AgentRunResult ok(String answer, int tokens, int costMs, String modelName) {
        AgentRunResult r = new AgentRunResult();
        r.setSuccess(true);
        r.setAnswer(answer == null ? "" : answer);
        r.setTotalTokens(tokens);
        r.setCostMs(costMs);
        r.setModelName(modelName);
        return r;
    }

    public static AgentRunResult fail(String errorMsg, int costMs) {
        AgentRunResult r = new AgentRunResult();
        r.setSuccess(false);
        r.setErrorMsg(errorMsg);
        r.setCostMs(costMs);
        return r;
    }

    /** 一次工具调用记录（名称、入参、结果摘要、耗时） */
    @Data
    public static class AgentToolRecord {
        private String name;
        private String argsJson;
        private String resultJson;
        private boolean success;
        private String errorMsg;
        private long costMs;

        public AgentToolRecord(String name, String argsJson, String resultJson,
                               boolean success, String errorMsg, long costMs) {
            this.name = name;
            this.argsJson = argsJson;
            this.resultJson = resultJson;
            this.success = success;
            this.errorMsg = errorMsg;
            this.costMs = costMs;
        }
    }
}
