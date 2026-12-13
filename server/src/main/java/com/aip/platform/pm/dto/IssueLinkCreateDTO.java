package com.aip.platform.pm.dto;

import lombok.Data;

/**
 * 创建议题关联入参
 */
@Data
public class IssueLinkCreateDTO {

    private Long fromIssueId;

    private Long toIssueId;

    private String linkType;
}
