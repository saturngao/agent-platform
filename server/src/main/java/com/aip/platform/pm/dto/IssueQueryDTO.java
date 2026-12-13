package com.aip.platform.pm.dto;

import lombok.Data;

/**
 * 议题查询条件
 */
@Data
public class IssueQueryDTO {

    private Long projectId;

    private String issueType;

    private String status;

    private Long assigneeId;

    private Long sprintId;
}
