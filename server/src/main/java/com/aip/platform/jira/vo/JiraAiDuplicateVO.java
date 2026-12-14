package com.aip.platform.jira.vo;

import lombok.Data;

/**
 * AI 疑似重复检测请求（创建表单/详情页「查重」入口，不阻塞保存）
 */
@Data
public class JiraAiDuplicateVO {

    /** 所属项目（候选召回范围，数据权限校验） */
    private Long projectId;

    /** 新 Issue 标题（必填） */
    private String title;

    /** 新 Issue 描述（可空） */
    private String description;

    /** 编辑场景排除自身 */
    private Long excludeIssueId;
}
