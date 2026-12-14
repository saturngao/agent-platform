package com.aip.platform.jira.vo;

import lombok.Data;

/**
 * AI 疑似重复检测结果项（Top N，含编号、标题、相似度分数与理由）
 */
@Data
public class JiraAiDuplicateItemVO {

    /** 既有 Issue ID（供关联「重复」或跳转） */
    private Long issueId;

    /** 既有 Issue 编号（如 NRM-1） */
    private String issueNo;

    /** 既有 Issue 标题 */
    private String title;

    /** 相似度分数（0~1） */
    private Double score;

    /** 判定理由 */
    private String reason;
}
