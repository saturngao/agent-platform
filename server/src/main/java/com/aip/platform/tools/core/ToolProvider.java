package com.aip.platform.tools.core;

import com.aip.platform.tools.entity.ToolDefinition;

/**
 * 工具来源解析器（design D7）
 *
 * <p>每种工具类型一个 provider：BuiltinToolProvider（内置工具）、
 * WorkflowToolProvider（已发布工作流）、SkillScriptToolProvider（技能脚本）、
 * HttpPluginToolProvider（声明式 HTTP 插件）。</p>
 */
public interface ToolProvider {

    /** 本 provider 负责的 ToolDefinition.toolType */
    String toolType();

    /**
     * 把工具定义解析为可执行 handle
     *
     * @param tool 工具定义（已通过启用状态校验）
     * @return 可执行工具
     * @throws com.aip.platform.common.BusinessException 来源对象不可用（工作流未发布等）
     */
    ToolHandle resolve(ToolDefinition tool);
}
