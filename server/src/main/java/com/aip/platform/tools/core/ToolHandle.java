package com.aip.platform.tools.core;

/**
 * 统一工具抽象（design D7）
 *
 * <p>四种 provider（BuiltinToolProvider / WorkflowToolProvider / SkillScriptToolProvider /
 * HttpPluginToolProvider）都解析为 {@code ToolHandle}，供 function calling 与
 * 工作流 tool 节点复用。</p>
 *
 * <p>{@code name} 已按 function calling 规则清洗（{@code ^[a-zA-Z0-9_-]{1,64}$}），
 * {@code originalRef} 保留原始引用（toolCode / defId / scriptId 等）供回映射。</p>
 */
public interface ToolHandle {

    /** 清洗后的工具名（function calling 安全字符） */
    String name();

    /** 用途说明（给大模型看，决定何时调用） */
    String description();

    /** 入参 JSON Schema（字符串形式） */
    String jsonSchema();

    /** 来源引用（toolCode / defId / scriptId 等，按 provider 语义解释） */
    String originalRef();

    /**
     * 执行工具
     *
     * @param argsJson 入参 JSON 字符串
     * @return 结果 JSON 字符串
     * @throws com.aip.platform.common.BusinessException 工具业务失败（停用/参数非法/下游失败）
     */
    String execute(String argsJson);
}
