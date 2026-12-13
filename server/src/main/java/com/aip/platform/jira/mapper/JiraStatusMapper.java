package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraStatus;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * JIRA 状态数据访问
 */
public interface JiraStatusMapper extends BaseMapper<JiraStatus> {

    /**
     * 项目内按状态名查状态ID（自动化 TRANSITION 动作按名称转迁用）
     */
    @Select("SELECT status_id FROM jira_status WHERE del_flag = 0 "
            + "AND project_id = #{projectId} AND name = #{name} LIMIT 1")
    Long selectStatusIdByName(@Param("projectId") Long projectId, @Param("name") String name);
}
