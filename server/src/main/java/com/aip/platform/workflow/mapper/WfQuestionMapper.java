package com.aip.platform.workflow.mapper;

import com.aip.platform.workflow.entity.WfQuestion;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 工作流人工介入问题数据访问
 */
public interface WfQuestionMapper extends BaseMapper<WfQuestion> {

    /** 按实例取问题列表（新→旧） */
    @Select("SELECT * FROM wf_question WHERE instance_id = #{instanceId} ORDER BY question_id DESC")
    List<WfQuestion> selectByInstanceId(@Param("instanceId") Long instanceId);

    /** 取某实例最新一条待回复问题 */
    @Select("SELECT * FROM wf_question WHERE instance_id = #{instanceId} AND status = 'PENDING' "
            + "ORDER BY question_id DESC LIMIT 1")
    WfQuestion selectLatestPending(@Param("instanceId") Long instanceId);
}
