package com.aip.platform.pm.dto;

import lombok.Data;

/**
 * 修改项目入参
 */
@Data
public class ProjectUpdateDTO {

    private Long projectId;

    private String projectName;

    private String description;

    private Long leadUserId;

    private String status;
}
