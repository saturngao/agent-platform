package com.aip.platform.jira.vo;

import lombok.Data;

/**
 * 看板跨列拖拽卡片请求（转迁 + 落点排序）
 */
@Data
public class JiraCardMoveVO {

    /** 被拖拽的 Issue ID */
    private Long issueId;

    /** 目标列ID（列映射状态即转迁目标状态） */
    private Long columnId;

    /** 落点上一张卡（null = 插到列首/空列首位） */
    private Long prevIssueId;

    /** 落点下一张卡（null = 追加到列尾） */
    private Long nextIssueId;
}
