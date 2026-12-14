package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraTransition;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * JIRA 状态转迁规则数据访问
 */
public interface JiraTransitionMapper extends BaseMapper<JiraTransition> {

    /**
     * 项目转迁规则列表（按 sort 升序，联查起止状态名与类别）
     */
    @Select("SELECT t.*, f.name AS from_status_name, s.name AS to_status_name, "
            + "s.category AS to_status_category FROM jira_transition t "
            + "LEFT JOIN jira_status f ON t.from_status_id = f.status_id "
            + "LEFT JOIN jira_status s ON t.to_status_id = s.status_id "
            + "WHERE t.del_flag = 0 AND t.project_id = #{projectId} "
            + "ORDER BY t.sort ASC, t.transition_id ASC")
    List<JiraTransition> selectByProject(@Param("projectId") Long projectId);

    /**
     * 从指定起始状态出发的可用转迁（列表/详情页转迁按钮用）
     */
    @Select("SELECT t.*, s.name AS to_status_name, s.category AS to_status_category "
            + "FROM jira_transition t "
            + "LEFT JOIN jira_status s ON t.to_status_id = s.status_id "
            + "WHERE t.del_flag = 0 AND t.project_id = #{projectId} "
            + "AND t.from_status_id = #{fromStatusId} "
            + "ORDER BY t.sort ASC, t.transition_id ASC")
    List<JiraTransition> selectFromStatus(@Param("projectId") Long projectId,
                                          @Param("fromStatusId") Long fromStatusId);

    /**
     * 起止状态对查规则（转迁校验链第一步：规则存在性）
     */
    @Select("SELECT * FROM jira_transition WHERE del_flag = 0 "
            + "AND project_id = #{projectId} AND from_status_id = #{fromStatusId} "
            + "AND to_status_id = #{toStatusId} ORDER BY sort ASC LIMIT 1")
    JiraTransition selectTransition(@Param("projectId") Long projectId,
                                     @Param("fromStatusId") Long fromStatusId,
                                     @Param("toStatusId") Long toStatusId);

    /**
     * 同起止状态对规则计数（保存时唯一性校验）
     */
    @Select("SELECT COUNT(1) FROM jira_transition WHERE del_flag = 0 "
            + "AND project_id = #{projectId} AND from_status_id = #{fromStatusId} "
            + "AND to_status_id = #{toStatusId} "
            + "AND transition_id <> #{excludeId}")
    long countPair(@Param("projectId") Long projectId,
                   @Param("fromStatusId") Long fromStatusId,
                   @Param("toStatusId") Long toStatusId,
                   @Param("excludeId") Long excludeId);
}
