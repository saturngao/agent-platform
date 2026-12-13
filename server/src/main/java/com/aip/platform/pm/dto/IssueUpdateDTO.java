package com.aip.platform.pm.dto;

import lombok.Data;

/**
 * 更新议题入参
 */
@Data
public class IssueUpdateDTO {

    private Long issueId;

    private String summary;

    private String description;

    private String status;

    private String priority;

    private String severity;

    private Long assigneeId;

    private Long sprintId;

    private Integer backlogOrder;
}
