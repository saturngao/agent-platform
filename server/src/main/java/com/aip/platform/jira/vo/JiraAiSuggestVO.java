package com.aip.platform.jira.vo;

import lombok.Data;

/**
 * AI 类型与优先级建议请求（创建/编辑 Issue 表单「AI 建议」入口）
 */
@Data
public class JiraAiSuggestVO {

    /** 所属项目（候选类型列表来源，数据权限校验） */
    private Long projectId;

    /** Issue 标题（必填） */
    private String title;

    /** Issue 描述（可空） */
    private String description;
}
