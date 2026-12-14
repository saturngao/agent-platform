package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraProjectMember;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * JIRA 项目成员数据访问
 */
public interface JiraProjectMemberMapper extends BaseMapper<JiraProjectMember> {

    /**
     * 查询项目成员（联用户表取账号与昵称）
     */
    @Select("SELECT m.*, u.username AS username, u.nickname AS nickname "
            + "FROM jira_project_member m LEFT JOIN sys_user u ON m.user_id = u.user_id "
            + "WHERE m.del_flag = 0 AND m.project_id = #{projectId} "
            + "ORDER BY m.member_id ASC")
    List<JiraProjectMember> selectMembersByProject(@Param("projectId") Long projectId);
}
