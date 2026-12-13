package com.aip.platform.pm.dto;

import lombok.Data;

import java.util.List;

/**
 * Backlog 重排入参
 */
@Data
public class BacklogReorderDTO {

    private Long projectId;

    private List<Long> issueIds;
}
