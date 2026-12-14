package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraIssueLink;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * JIRA Issue 关联数据访问
 */
public interface JiraIssueLinkMapper extends BaseMapper<JiraIssueLink> {

    /**
     * 按唯一键查关联（含逻辑删除行；uk_link 与逻辑删除共存，复活语义用）
     */
    @Select("SELECT * FROM jira_issue_link WHERE from_issue_id = #{fromId} "
            + "AND to_issue_id = #{toId} AND link_type = #{linkType} LIMIT 1")
    JiraIssueLink selectAny(@Param("fromId") Long fromId, @Param("toId") Long toId,
                            @Param("linkType") String linkType);

    /**
     * 复活逻辑删除行（重新建立同键关联时复用，避免撞 uk_link）
     */
    @Update("UPDATE jira_issue_link SET del_flag = 0, update_by = #{updateBy} "
            + "WHERE link_id = #{linkId}")
    int resurrect(@Param("linkId") Long linkId, @Param("updateBy") String updateBy);
}
