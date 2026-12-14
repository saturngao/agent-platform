package com.aip.platform.jira.vo;

import lombok.Data;

/**
 * 看板数据查询条件（快速筛选仅影响当前视图，不修改数据）
 */
@Data
public class JiraBoardQuery {

    /** 项目ID（必填） */
    private Long projectId;

    /** SprintID（Scrum 看板范围；null = 不按 Sprint 过滤，Kanban 全项目） */
    private Long sprintId;

    /** 经办人过滤（"只看我的"由前端传当前用户ID） */
    private Long assigneeId;

    /** 类型过滤（"仅缺陷"等） */
    private Long issueTypeId;

    /** Epic 过滤（Epic 面板联动跳转） */
    private Long epicId;

    /** 标签过滤 */
    private Long labelId;
}
