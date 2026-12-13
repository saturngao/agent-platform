package com.aip.platform.jira.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * JIRA 站内通知
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_notification")
public class JiraNotification extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "notification_id", type = IdType.AUTO)
    private Long notificationId;

    /** 接收用户 ID */
    private Long userId;

    /** 事件类型：ASSIGNED/TRANSITIONED/COMMENTED/MENTIONED/SPRINT/OVERDUE/WORKFLOW_FAIL */
    private String eventType;

    /** 标题 */
    private String title;

    /** 内容摘要 */
    private String content;

    /** 相关 Issue 编号（聚合通知存首个编号） */
    private String issueNo;

    /** 聚合的 Issue 编号列表（逗号分隔，批量事件一条通知） */
    private String batchIds;

    /** 已读：0 未读 1 已读 */
    private Integer readFlag;

    /** 0 正常 2 删除（保留 90 天后可由清理策略归档删除） */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段 ====================

    /** 解析出的 Issue ID（前端跳转详情用，按 issue_no 反查） */
    @TableField(exist = false)
    private Long issueId;
}
