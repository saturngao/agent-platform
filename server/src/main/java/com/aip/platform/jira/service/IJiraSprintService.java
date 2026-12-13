package com.aip.platform.jira.service;

import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraSprint;

import java.util.List;

/**
 * JIRA Sprint 服务（生命周期 + 规划 + Backlog 排序，spec jira/agile-planning）
 */
public interface IJiraSprintService {

    /** 项目 Sprint 列表（新→旧，含 Issue/未完成统计） */
    List<JiraSprint> selectSprints(Long projectId);

    /** 创建 Sprint（起止校验：end >= start） */
    JiraSprint insertSprint(JiraSprint sprint);

    /** 编辑 Sprint（已关闭不可修改；起止校验） */
    int updateSprint(JiraSprint sprint);

    /** 删除 Sprint（仅未启动可删；其 Issue 移回 Backlog） */
    int deleteSprint(Long sprintId);

    /**
     * 启动 Sprint：必须已设置起止日期；项目同时只能有一个进行中 Sprint
     */
    int startSprint(Long sprintId);

    /**
     * 关闭 Sprint：未完成 Issue 移回 Backlog（moveTo="BACKLOG"）或移入指定 Sprint；
     * 关闭后统计固定、Issue 集合不可再变更
     *
     * @param moveTo "BACKLOG" 或目标 SprintID 字符串
     */
    int closeSprint(Long sprintId, String moveTo);

    /**
     * Sprint 规划：Issue 移入（action=ADD）/移出（action=REMOVE）。
     * 已关闭 Sprint 的 Issue 集合不可变更；进行中 Sprint 移出需 jira:sprint:edit。
     */
    int planIssues(Long sprintId, List<Long> issueIds, boolean add);

    /** Backlog 视图（按 backlog_rank 升序，刷新后顺序保持） */
    List<JiraIssue> selectBacklog(Long projectId);

    /** Backlog 拖拽排序持久化（中值插入 + 间距耗尽整段重整） */
    int reorderBacklog(Long issueId, Long prevIssueId, Long nextIssueId);

    /** 加载 Sprint 并校验存在；不存在抛业务异常 */
    JiraSprint requireSprint(Long sprintId);
}
