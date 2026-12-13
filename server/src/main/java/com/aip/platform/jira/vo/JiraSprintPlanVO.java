package com.aip.platform.jira.vo;

import lombok.Data;

import java.util.List;

/**
 * Sprint 规划请求（Backlog 与 Sprint 之间移入/移出 Issue）
 */
@Data
public class JiraSprintPlanVO {

    /** 目标 SprintID */
    private Long sprintId;

    /** 操作的 Issue ID 列表 */
    private List<Long> issueIds;

    /** ADD = 移入 Sprint；REMOVE = 移出（回 Backlog） */
    private String action;
}
