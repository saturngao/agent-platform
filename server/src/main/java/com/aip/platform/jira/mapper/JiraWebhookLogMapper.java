package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraWebhookLog;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * JIRA Webhook 投递日志数据访问
 */
public interface JiraWebhookLogMapper extends BaseMapper<JiraWebhookLog> {

    /**
     * webhook 投递日志（按时间倒序）
     */
    @Select("SELECT * FROM jira_webhook_log WHERE del_flag = 0 "
            + "AND webhook_id = #{webhookId} ORDER BY log_id DESC LIMIT 50")
    List<JiraWebhookLog> selectByWebhook(@Param("webhookId") Long webhookId);
}
