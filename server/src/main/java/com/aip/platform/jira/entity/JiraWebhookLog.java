package com.aip.platform.jira.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * JIRA Webhook 投递日志（最终成功/失败与重试次数）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_webhook_log")
public class JiraWebhookLog extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "log_id", type = IdType.AUTO)
    private Long logId;

    /** Webhook ID */
    private Long webhookId;

    /** 事件类型 */
    private String event;

    /** 请求体摘要 */
    private String payload;

    /** 投递状态：SUCCESS/FAILED */
    private String status;

    /** 已重试次数 */
    private Integer retryCount;

    /** 最后错误 */
    private String lastError;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;
}
