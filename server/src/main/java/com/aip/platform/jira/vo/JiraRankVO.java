package com.aip.platform.jira.vo;

import lombok.Data;

/**
 * Backlog/看板列内拖拽排序请求：prevIssueId/nextIssueId 为落点相邻卡
 */
@Data
public class JiraRankVO {

    /** 被拖拽的 Issue ID */
    private Long issueId;

    /** 落点上一张卡（null = 插到最前/空段首位） */
    private Long prevIssueId;

    /** 落点下一张卡（null = 追加到末尾） */
    private Long nextIssueId;
}
