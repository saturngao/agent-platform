package com.aip.platform.pm.dto;

import lombok.Data;

/**
 * 项目列表查询入参
 */
@Data
public class ProjectQueryDTO {

    private String projectName;

    private String status;
}
