package com.aip.platform.pm.service;

import com.aip.platform.pm.dto.SprintCreateDTO;
import com.aip.platform.pm.entity.PmSprint;

import java.util.List;

/**
 * Sprint 服务
 */
public interface ISprintService {

    Long createSprint(SprintCreateDTO dto);

    List<PmSprint> listSprints(Long projectId);

    PmSprint getSprint(Long sprintId);

    void startSprint(Long sprintId);

    void completeSprint(Long sprintId);

    void addIssue(Long sprintId, Long issueId);

    void removeIssue(Long issueId);
}
