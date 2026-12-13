package com.aip.platform.jira.vo;

import lombok.Data;

/**
 * AI 类型与优先级建议结果（仅展示参考，不自动写入表单）
 */
@Data
public class JiraAiSuggestResultVO {

    /** 建议类型名（如 缺陷） */
    private String typeName;

    /** 建议类型ID（项目内同名启用类型匹配时回填，供前端一键采纳） */
    private Long typeId;

    /** 建议优先级（中文标签：最高/高/中/低/最低） */
    private String priorityLabel;

    /** 建议优先级枚举值（HIGHEST/HIGH/MEDIUM/LOW/LOWEST，供采纳） */
    private String priorityValue;

    /** 一句理由 */
    private String reason;
}
