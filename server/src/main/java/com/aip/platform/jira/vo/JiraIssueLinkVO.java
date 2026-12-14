package com.aip.platform.jira.vo;

import lombok.Data;

/**
 * Issue 关联展示 VO（详情页双向展示：OUT = 我发起的关联，IN = 别人指向我的关联）
 */
@Data
public class JiraIssueLinkVO {

    private Long linkId;

    /** 关联类型：BLOCKS / DUPLICATES / RELATES */
    private String linkType;

    /** 方向：OUT（fromIssue 为当前 Issue）/ IN（toIssue 为当前 Issue） */
    private String direction;

    /** 对端 Issue ID */
    private Long issueId;

    /** 对端 Issue 编号 */
    private String issueNo;

    /** 对端标题 */
    private String title;

    /** 对端类型名 */
    private String typeName;

    /** 对端状态 ID */
    private Long statusId;

    /** 对端状态名 */
    private String statusName;

    /** 对端状态类别 */
    private String statusCategory;

    /** 对端经办人 */
    private String assigneeName;
}
