package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraSprint;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * JIRA Sprint 数据访问
 */
public interface JiraSprintMapper extends BaseMapper<JiraSprint> {

    /**
     * 项目的 Sprint 列表（新 → 旧，含 Issue 数/未完成数统计），数据权限由 Service 校验项目可见性
     */
    @Select("SELECT sp.*, "
            + "(SELECT COUNT(1) FROM jira_issue i WHERE i.sprint_id = sp.sprint_id AND i.del_flag = 0) AS issue_count, "
            + "(SELECT COUNT(1) FROM jira_issue i JOIN jira_status s ON i.status_id = s.status_id "
            + " WHERE i.sprint_id = sp.sprint_id AND i.del_flag = 0 AND s.category <> 'DONE') AS open_count "
            + "FROM jira_sprint sp "
            + "WHERE sp.project_id = #{projectId} AND sp.del_flag = 0 "
            + "ORDER BY sp.sprint_id DESC")
    List<JiraSprint> selectSprintList(@Param("projectId") Long projectId);

    /**
     * 项目当前进行中的 Sprint（单活跃约束）
     */
    @Select("SELECT * FROM jira_sprint "
            + "WHERE project_id = #{projectId} AND status = 'ACTIVE' AND del_flag = 0 "
            + "ORDER BY sprint_id DESC LIMIT 1")
    JiraSprint selectActiveSprint(@Param("projectId") Long projectId);
}
