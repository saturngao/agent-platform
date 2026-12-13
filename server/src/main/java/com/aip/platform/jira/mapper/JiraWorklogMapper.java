package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraWorklog;
import com.aip.platform.jira.vo.JiraWorklogQuery;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.util.List;

/**
 * JIRA 工时登记数据访问
 *
 * <p>工时报表按「归属 Issue」聚合（spec：Sprint/项目/人维度按归属 Issue 聚合，
 * 人员维度取 Issue 经办人，非登记人）；被逻辑删除的登记不计入。</p>
 */
public interface JiraWorklogMapper extends BaseMapper<JiraWorklog> {

    /** 数据权限：非超管仅可见「经办人是自己的」或「自己是项目成员的」项目内的 Issue 的登记 */
    String DATA_PERMISSION = "<if test=\"!isAdmin\"> AND (j.assignee_id = #{userId}"
            + " OR EXISTS (SELECT 1 FROM jira_project_member pm WHERE pm.project_id = j.project_id"
            + " AND pm.user_id = #{userId} AND pm.del_flag = 0))</if>";

    /** 报表联查列：Issue/项目/Sprint/经办人/登记人展示名 */
    String REPORT_COLUMNS = "SELECT w.*, j.issue_no, j.title AS issue_title, p.name AS project_name, "
            + "s.name AS sprint_name, j.assignee_name AS assignee_name, "
            + "COALESCE(u.nickname, u.username, w.create_by) AS author_name ";

    String REPORT_FROM = "FROM jira_worklog w "
            + "JOIN jira_issue j ON w.issue_id = j.issue_id AND j.del_flag = 0 "
            + "LEFT JOIN jira_project p ON j.project_id = p.project_id "
            + "LEFT JOIN jira_sprint s ON j.sprint_id = s.sprint_id "
            + "LEFT JOIN sys_user u ON w.create_by = u.username "
            + "WHERE w.del_flag = 0 ";

    String REPORT_CONDITIONS =
            "<if test=\"q.projectId != null\"> AND j.project_id = #{q.projectId}</if>"
                    + "<if test=\"q.sprintId != null\"> AND j.sprint_id = #{q.sprintId}</if>"
                    + "<if test=\"q.assigneeId != null\"> AND j.assignee_id = #{q.assigneeId}</if>"
                    + "<if test=\"q.issueId != null\"> AND w.issue_id = #{q.issueId}</if>"
                    + "<if test=\"q.beginDate != null and q.beginDate != ''\"> AND w.work_date &gt;= #{q.beginDate}</if>"
                    + "<if test=\"q.endDate != null and q.endDate != ''\"> AND w.work_date &lt;= #{q.endDate}</if>"
                    // 数据权限
                    + DATA_PERMISSION
                    + " ORDER BY w.work_date DESC, w.worklog_id DESC";

    /**
     * 工时报表明细（项目/Sprint/人员/日期范围过滤 + 数据权限）
     */
    @Select("<script>" + REPORT_COLUMNS + REPORT_FROM + REPORT_CONDITIONS + "</script>")
    List<JiraWorklog> selectReportList(@Param("q") JiraWorklogQuery q,
                                       @Param("isAdmin") boolean isAdmin,
                                       @Param("userId") Long userId);

    /**
     * 某 Issue 的有效登记列表（时间倒序，含 Issue/经办人/登记人展示名）
     */
    @Select("SELECT w.*, j.issue_no, j.title AS issue_title, p.name AS project_name, "
            + "j.assignee_name AS assignee_name, "
            + "COALESCE(u.nickname, u.username, w.create_by) AS author_name "
            + "FROM jira_worklog w "
            + "JOIN jira_issue j ON w.issue_id = j.issue_id "
            + "LEFT JOIN jira_project p ON j.project_id = p.project_id "
            + "LEFT JOIN sys_user u ON w.create_by = u.username "
            + "WHERE w.issue_id = #{issueId} AND w.del_flag = 0 "
            + "ORDER BY w.create_time DESC, w.worklog_id DESC")
    List<JiraWorklog> selectByIssue(@Param("issueId") Long issueId);

    /**
     * 某 Issue 的有效登记工时合计（被删除的登记不计入）
     */
    @Select("SELECT COALESCE(SUM(hours_spent), 0) FROM jira_worklog "
            + "WHERE issue_id = #{issueId} AND del_flag = 0")
    BigDecimal sumHoursByIssue(@Param("issueId") Long issueId);
}
