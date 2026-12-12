package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraIssue;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

/**
 * JIRA Issue 数据访问
 */
public interface JiraIssueMapper extends BaseMapper<JiraIssue> {

    /** 查询列：联查项目/类型/状态/Epic/组件/报告人取展示名 */
    String ISSUE_COLUMNS = "SELECT j.*, p.name AS project_name, t.name AS type_name, "
            + "s.name AS status_name, s.category AS status_category, e.name AS epic_name, "
            + "c.name AS component_name, ur.nickname AS reporter_name "
            + "FROM jira_issue j "
            + "LEFT JOIN jira_project p ON j.project_id = p.project_id "
            + "LEFT JOIN jira_issue_type t ON j.issue_type_id = t.type_id "
            + "LEFT JOIN jira_status s ON j.status_id = s.status_id "
            + "LEFT JOIN jira_epic e ON j.epic_id = e.epic_id "
            + "LEFT JOIN jira_component c ON j.component_id = c.component_id "
            + "LEFT JOIN sys_user ur ON j.reporter_id = ur.user_id "
            + "WHERE j.del_flag = 0 ";

    /** 动态条件 + 数据权限 */
    String ISSUE_CONDITIONS =
            "<if test=\"q.issueId != null\"> AND j.issue_id = #{q.issueId}</if>"
                    + "<if test=\"q.projectId != null\"> AND j.project_id = #{q.projectId}</if>"
                    + "<if test=\"q.issueTypeId != null\"> AND j.issue_type_id = #{q.issueTypeId}</if>"
                    + "<if test=\"q.statusId != null\"> AND j.status_id = #{q.statusId}</if>"
                    + "<if test=\"q.assigneeId != null\"> AND j.assignee_id = #{q.assigneeId}</if>"
                    + "<if test=\"q.priority != null and q.priority != ''\"> AND j.priority = #{q.priority}</if>"
                    + "<if test=\"q.sprintId != null\"> AND j.sprint_id = #{q.sprintId}</if>"
                    + "<if test=\"q.epicId != null\"> AND j.epic_id = #{q.epicId}</if>"
                    + "<if test=\"q.parentId != null\"> AND j.parent_id = #{q.parentId}</if>"
                    + "<if test=\"q.componentId != null\"> AND j.component_id = #{q.componentId}</if>"
                    + "<if test=\"q.issueNo != null and q.issueNo != ''\"> AND j.issue_no = #{q.issueNo}</if>"
                    + "<if test=\"q.title != null and q.title != ''\"> AND j.title LIKE concat('%', #{q.title}, '%')</if>"
                    + "<if test=\"q.inBacklog != null and q.inBacklog\"> AND j.sprint_id IS NULL</if>"
                    // 创建时间区间（beginTime/endTime 为 yyyy-MM-dd）
                    + "<if test=\"q.beginTime != null and q.beginTime != ''\">"
                    + " AND j.create_time &gt;= #{q.beginTime}</if>"
                    + "<if test=\"q.endTime != null and q.endTime != ''\">"
                    + " AND j.create_time &lt;= concat(#{q.endTime}, ' 23:59:59')</if>"
                    // 数据权限：非超管只能看「被指派给自己的」或「自己是项目成员的」项目内的 Issue
                    + "<if test=\"!isAdmin\"> AND (j.assignee_id = #{userId}"
                    + " OR EXISTS (SELECT 1 FROM jira_project_member pm WHERE pm.project_id = j.project_id"
                    + " AND pm.user_id = #{userId} AND pm.del_flag = 0))</if>"
                    + " ORDER BY j.issue_id DESC";

    /**
     * 分页查询 Issue
     */
    @Select("<script>" + ISSUE_COLUMNS + ISSUE_CONDITIONS + "</script>")
    IPage<JiraIssue> selectIssuePage(IPage<JiraIssue> page, @Param("q") JiraIssue q,
                                     @Param("isAdmin") boolean isAdmin, @Param("userId") Long userId);

    /**
     * 不分页查询 Issue（导出/详情）
     */
    @Select("<script>" + ISSUE_COLUMNS + ISSUE_CONDITIONS + "</script>")
    List<JiraIssue> selectIssueList(@Param("q") JiraIssue q,
                                    @Param("isAdmin") boolean isAdmin, @Param("userId") Long userId);

    /**
     * Backlog 尾部排序键（追加新 Issue 用）
     */
    @Select("SELECT COALESCE(MAX(backlog_rank), 0) FROM jira_issue "
            + "WHERE project_id = #{projectId} AND del_flag = 0 AND sprint_id IS NULL")
    Double selectMaxBacklogRank(@Param("projectId") Long projectId);

    /**
     * 级联逻辑删除子任务
     */
    @Update("UPDATE jira_issue SET del_flag = 2 WHERE parent_id = #{issueId} AND del_flag = 0")
    int deleteChildren(@Param("issueId") Long issueId);

    /**
     * 按状态类别统计（数据权限 + 可选项目过滤）
     */
    @Select("<script>SELECT s.category AS category, COUNT(1) AS cnt FROM jira_issue j "
            + "JOIN jira_status s ON j.status_id = s.status_id WHERE j.del_flag = 0 "
            + "<if test=\"projectId != null\"> AND j.project_id = #{projectId}</if>"
            + "<if test=\"!isAdmin\"> AND (j.assignee_id = #{userId}"
            + " OR EXISTS (SELECT 1 FROM jira_project_member pm WHERE pm.project_id = j.project_id"
            + " AND pm.user_id = #{userId} AND pm.del_flag = 0))</if>"
            + " GROUP BY s.category</script>")
    List<Map<String, Object>> selectCategoryStat(@Param("projectId") Long projectId,
                                                 @Param("isAdmin") boolean isAdmin,
                                                 @Param("userId") Long userId);
}
