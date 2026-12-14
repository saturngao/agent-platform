package com.aip.platform.jira.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * JIRA Webhook 注册（事件推送）
 *
 * <p>订阅事件（逗号分隔）：CREATED/TRANSITIONED/ASSIGNED/COMMENTED；
 * 推送 POST JSON，签名头 X-Jira-Signature = HMAC-SHA256(secret, body)。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_webhook")
public class JiraWebhook extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "webhook_id", type = IdType.AUTO)
    private Long webhookId;

    /** 项目ID */
    private Long projectId;

    /** 推送地址 */
    private String url;

    /** 签名密钥（HMAC-SHA256） */
    private String secret;

    /** 订阅事件（逗号分隔） */
    private String events;

    /** 是否启用 0/1 */
    private Integer enabled;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;
}
