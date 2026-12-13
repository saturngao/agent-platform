package com.aip.platform.pm.dto;

import lombok.Data;

/**
 * 项目成员维护入参
 */
@Data
public class ProjectMemberDTO {

    private Long projectId;

    private Long userId;

    private String role;
}
