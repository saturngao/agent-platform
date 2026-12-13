package com.aip.platform.pm.dto;

import lombok.Data;

/**
 * 创建议题入参
 */
@Data
public class IssueCreateDTO {

    private Long projectId;

    private String issueType;

    private String summary;

    private String description;

    private Long parentIssueId;

    private Long sprintId;

    private String status;

    private String priority;

    private String severity;

    private Long assigneeId;

    private Integer backlogOrder;
}
