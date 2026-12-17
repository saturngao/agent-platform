package com.aip.platform.tools.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 工具/插件注册（对应表 tool_definition）
 *
 * <p>统一的工具抽象：内置工具、已发布工作流、技能脚本、声明式 HTTP 插件，
 * 供智能体 function calling 与工作流 tool 节点复用。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("tool_definition")
public class ToolDefinition extends BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 类型：内置工具 */
    public static final String TYPE_BUILTIN = "BUILTIN";
    /** 类型：已发布工作流 */
    public static final String TYPE_WORKFLOW = "WORKFLOW";
    /** 类型：技能脚本 */
    public static final String TYPE_SKILL_SCRIPT = "SKILL_SCRIPT";
    /** 类型：自定义 HTTP 插件 */
    public static final String TYPE_CUSTOM_HTTP = "CUSTOM_HTTP";

    /** 状态：正常 */
    public static final int STATUS_ENABLED = 0;
    /** 状态：停用 */
    public static final int STATUS_DISABLED = 1;

    @TableId(value = "tool_id", type = IdType.AUTO)
    private Long toolId;

    /** 工具编码（全局唯一） */
    private String toolCode;

    /** 工具名称 */
    private String toolName;

    /** BUILTIN / WORKFLOW / SKILL_SCRIPT / CUSTOM_HTTP */
    private String toolType;

    /** 用途说明（给大模型看，决定何时调用） */
    private String description;

    /** 图标 emoji */
    private String icon;

    /** 入参 JSON Schema */
    private String inputSchema;

    /** 出参说明 */
    private String outputDesc;

    /** 来源对象ID：WORKFLOW=def_id / SKILL_SCRIPT=script_id */
    private Long refId;

    /** CUSTOM_HTTP 插件配置 JSON */
    private String configJson;

    /** 归属部门（数据权限） */
    private Long deptId;

    /** 0正常 1停用 */
    private Integer status;

    /** 删除标记：0 存在 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag;
}
