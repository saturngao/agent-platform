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
 * JIRA Issue 关注者
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_watcher")
public class JiraWatcher extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "watcher_id", type = IdType.AUTO)
    private Long watcherId;

    /** Issue ID */
    private Long issueId;

    /** 关注用户 ID（报告人/经办人变更时自动加入） */
    private Long userId;

    /** 0 正常 2 删除（取关；uk(issue_id,user_id) 要求重关注走复活） */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段 ====================

    /** 用户名 */
    @TableField(exist = false)
    private String userName;

    /** 展示名（昵称兜底用户名） */
    @TableField(exist = false)
    private String nickname;
}
