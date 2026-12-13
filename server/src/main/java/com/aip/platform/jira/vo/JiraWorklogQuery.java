package com.aip.platform.jira.vo;

import lombok.Data;

/**
 * 工时报表查询条件（spec：按项目、Sprint、人员、日期范围过滤）
 *
 * <p>人员维度按归属 Issue 的经办人聚合（assigneeId），与列表/详情的经办人含义一致。</p>
 */
@Data
public class JiraWorklogQuery {

    /** 项目过滤 */
    private Long projectId;

    /** Sprint 过滤 */
    private Long sprintId;

    /** 人员过滤（Issue 经办人） */
    private Long assigneeId;

    /** Issue 过滤 */
    private Long issueId;

    /** 日期范围起始（yyyy-MM-dd） */
    private String beginDate;

    /** 日期范围结束（yyyy-MM-dd） */
    private String endDate;
}
