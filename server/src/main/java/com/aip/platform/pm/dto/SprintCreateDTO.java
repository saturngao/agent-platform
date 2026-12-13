package com.aip.platform.pm.dto;

import lombok.Data;

import java.time.LocalDate;

/**
 * 创建 Sprint 入参
 */
@Data
public class SprintCreateDTO {

    private Long projectId;

    private String sprintName;

    private LocalDate startDate;

    private LocalDate endDate;
}
