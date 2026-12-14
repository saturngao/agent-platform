package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraComment;
import com.aip.platform.system.entity.User;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * JIRA Issue 评论数据访问
 */
public interface JiraCommentMapper extends BaseMapper<JiraComment> {

    /**
     * 某 Issue 的评论列表（时间正序，逻辑删除不展示；作者名联查 sys_user）
     */
    @Select("SELECT c.*, COALESCE(u.nickname, u.username, c.create_by) AS author_name "
            + "FROM jira_comment c LEFT JOIN sys_user u ON c.create_by = u.username "
            + "WHERE c.issue_id = #{issueId} AND c.del_flag = 0 "
            + "ORDER BY c.create_time ASC, c.comment_id ASC")
    List<JiraComment> selectByIssue(@Param("issueId") Long issueId);

    /**
     * 按用户名解析用户 ID（@提及解析用，直查不走数据权限）
     */
    @Select("SELECT user_id FROM sys_user WHERE username = #{username} AND del_flag = 0 LIMIT 1")
    Long selectUserIdByUsername(@Param("username") String username);

    /**
     * 按昵称解析用户 ID（@提及支持中文昵称，直查不走数据权限）
     */
    @Select("SELECT user_id FROM sys_user WHERE nickname = #{nickname} AND del_flag = 0 LIMIT 1")
    Long selectUserIdByNickname(@Param("nickname") String nickname);

    /**
     * 按用户 ID 查用户（提及名回显/作者名兜底，直查不走数据权限）
     */
    @Select("SELECT * FROM sys_user WHERE user_id = #{userId} AND del_flag = 0 LIMIT 1")
    User selectUserById(@Param("userId") Long userId);
}
