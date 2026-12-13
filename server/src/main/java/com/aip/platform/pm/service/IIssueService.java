package com.aip.platform.pm.service;

import com.aip.platform.pm.dto.BacklogReorderDTO;
import com.aip.platform.pm.dto.IssueCreateDTO;
import com.aip.platform.pm.dto.IssueQueryDTO;
import com.aip.platform.pm.dto.IssueUpdateDTO;
import com.aip.platform.pm.entity.PmIssue;

import java.util.List;

/**
 * 议题服务
 */
public interface IIssueService {

    Long createIssue(IssueCreateDTO dto);

    List<PmIssue> listIssues(IssueQueryDTO query);

    PmIssue getIssue(Long issueId);

    void updateIssue(IssueUpdateDTO dto);

    void reorderBacklog(BacklogReorderDTO dto);

    void moveStatus(Long issueId, String status);
}
