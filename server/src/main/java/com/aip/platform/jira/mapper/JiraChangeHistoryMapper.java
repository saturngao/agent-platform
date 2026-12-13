package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraChangeHistory;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * JIRA Issue 变更历史数据访问
 */
public interface JiraChangeHistoryMapper extends BaseMapper<JiraChangeHistory> {

    /**
     * Issue 变更历史（按时间倒序，spec：不可编辑、倒序展示）
     */
    @Select("SELECT * FROM jira_change_history WHERE del_flag = 0 AND issue_id = #{issueId} "
            + "ORDER BY history_id DESC")
    List<JiraChangeHistory> selectByIssue(@Param("issueId") Long issueId);

    /**
     * 项目内某字段的全部变更事件（按时间正序，报表按日回放用：状态/经办人/Sprint 等）；
     * 仅统计未被逻辑删除的 Issue，并按 Issue 数据权限三参数过滤
     */
    @Select("<script>SELECT h.* FROM jira_change_history h "
            + "JOIN jira_issue j ON h.issue_id = j.issue_id "
            + "WHERE h.del_flag = 0 AND j.del_flag = 0 AND h.field_name = #{fieldName} "
            + "<if test=\"projectId != null\"> AND j.project_id = #{projectId}</if>"
            + "<if test=\"!isAdmin\"> AND (j.assignee_id = #{userId}"
            + " OR EXISTS (SELECT 1 FROM jira_project_member pm WHERE pm.project_id = j.project_id"
            + " AND pm.user_id = #{userId} AND pm.del_flag = 0))</if>"
            + " ORDER BY h.create_time ASC, h.history_id ASC</script>")
    List<JiraChangeHistory> selectProjectFieldChanges(@Param("projectId") Long projectId,
                                                      @Param("fieldName") String fieldName,
                                                      @Param("isAdmin") boolean isAdmin,
                                                      @Param("userId") Long userId);
}
