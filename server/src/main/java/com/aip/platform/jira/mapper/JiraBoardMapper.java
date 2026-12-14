package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraBoard;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * JIRA 看板数据访问
 */
public interface JiraBoardMapper extends BaseMapper<JiraBoard> {

    /**
     * 项目的看板列表（含列配置回填），数据权限由 Service 校验项目可见性
     */
    @Select("SELECT * FROM jira_board "
            + "WHERE project_id = #{projectId} AND del_flag = 0 "
            + "ORDER BY board_id ASC")
    List<JiraBoard> selectBoardList(@Param("projectId") Long projectId);
}
