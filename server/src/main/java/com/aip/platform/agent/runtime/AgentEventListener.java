package com.aip.platform.agent.runtime;

/**
 * 智能体运行事件回调（D6）
 *
 * <p>同步与流式两条链路各自实现：同步链路只关心工具记录；
 * 流式链路用 {@code onToolStart/onToolEnd} 推送"正在调用工具"事件、
 * {@code onTextDelta} 推送最终答案文本增量。全部方法提供空默认实现，实现方按需覆盖。</p>
 */
public interface AgentEventListener {

    /** 工具开始执行（argsJson 为模型给出的入参原文） */
    default void onToolStart(String toolName, String argsJson) {
    }

    /** 工具执行结束（成功与失败都回调，结果/错误见 result） */
    default void onToolEnd(String toolName, AgentToolResult result) {
    }

    /** 最终答案文本增量（仅流式链路使用） */
    default void onTextDelta(String delta) {
    }

    /** 运行出错 */
    default void onError(String errorMsg) {
    }
}
