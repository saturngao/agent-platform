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
}
