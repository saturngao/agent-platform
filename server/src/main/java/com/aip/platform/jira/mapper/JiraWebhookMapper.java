package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraWebhook;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * JIRA Webhook 数据访问
 */
public interface JiraWebhookMapper extends BaseMapper<JiraWebhook> {

    /**
     * 项目 webhook 列表
     */
    @Select("SELECT * FROM jira_webhook WHERE del_flag = 0 AND project_id = #{projectId} "
            + "ORDER BY webhook_id DESC")
    List<JiraWebhook> selectByProject(@Param("projectId") Long projectId);

    /**
     * 项目内订阅指定事件且启用的 webhook（事件推送用；FIND_IN_SET 与 H2/MySQL 双兼容改用逗号包含匹配）
     */
    @Select("SELECT * FROM jira_webhook WHERE del_flag = 0 AND enabled = 1 "
            + "AND project_id = #{projectId} "
            + "AND CONCAT(',', events, ',') LIKE CONCAT('%,', #{event}, ',%')")
    List<JiraWebhook> selectEnabledByEvent(@Param("projectId") Long projectId,
                                            @Param("event") String event);

    /**
     * 项目内全部启用的 webhook（自动化 WEBHOOK 动作：显式动作不做订阅过滤）
     */
    @Select("SELECT * FROM jira_webhook WHERE del_flag = 0 AND enabled = 1 "
            + "AND project_id = #{projectId}")
    List<JiraWebhook> selectEnabledByProject(@Param("projectId") Long projectId);
}
