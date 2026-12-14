package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraAutomationRule;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * JIRA 自动化规则数据访问
 */
public interface JiraAutomationRuleMapper extends BaseMapper<JiraAutomationRule> {

    /**
     * 项目规则列表
     */
    @Select("SELECT * FROM jira_automation_rule WHERE del_flag = 0 "
            + "AND project_id = #{projectId} ORDER BY rule_id DESC")
    List<JiraAutomationRule> selectByProject(@Param("projectId") Long projectId);

    /**
     * 项目内指定触发器的启用规则（执行器查询）
     */
    @Select("SELECT * FROM jira_automation_rule WHERE del_flag = 0 AND enabled = 1 "
            + "AND project_id = #{projectId} AND `trigger` = #{trigger} ORDER BY rule_id ASC")
    List<JiraAutomationRule> selectEnabledByTrigger(@Param("projectId") Long projectId,
                                                     @Param("trigger") String trigger);
}
