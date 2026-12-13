package com.aip.platform.pm.dto;

import lombok.Data;

/**
 * 创建项目入参
 */
@Data
public class ProjectCreateDTO {

    private String projectKey;

    private String projectName;

    private String description;

    private Long leadUserId;
}
