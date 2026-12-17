package com.aip.platform.tools.dto;

import lombok.Data;

/**
 * 工具查询条件（6.1：类型筛选 + 名称/编码模糊 + 状态）
 */
@Data
public class ToolQuery {

    /** 名称/编码模糊 */
    private String keyword;

    /** BUILTIN / WORKFLOW / SKILL_SCRIPT / CUSTOM_HTTP */
    private String toolType;

    /** 状态：0 正常 1 停用（null 全部） */
    private Integer status;
}
