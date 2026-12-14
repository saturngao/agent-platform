package com.aip.platform.jira.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * JIRA Issue 关联（有向）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_issue_link")
public class JiraIssueLink extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "link_id", type = IdType.AUTO)
    private Long linkId;

    /** 发起方 Issue ID */
    private Long fromIssueId;

    /** 目标方 Issue ID */
    private Long toIssueId;

    /** 关联类型：BLOCKS / DUPLICATES / RELATES */
    private String linkType;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;
}
