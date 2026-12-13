package com.aip.platform.pm.mapper;

import com.aip.platform.pm.entity.PmProject;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 项目 Mapper
 */
public interface PmProjectMapper extends BaseMapper<PmProject> {

    @Update("UPDATE pm_project SET issue_seq = IFNULL(issue_seq, 0) + 1 "
            + "WHERE project_id = #{projectId} AND del_flag = 0")
    int incrementIssueSeq(@Param("projectId") Long projectId);
}
