package com.aip.platform.pm.util;

import com.aip.platform.pm.dto.IssueQueryDTO;
import com.aip.platform.pm.entity.PmIssue;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IssueQueryFilterTest {

    @Test
    void appliesProjectTypeStatusAssigneeAndSprintTogether() {
        List<PmIssue> issues = List.of(
                issue(1L, 1L, "EPIC", "TODO", 11L, null),
                issue(2L, 1L, "STORY", "IN_PROGRESS", 13L, 7L),
                issue(3L, 1L, "STORY", "IN_PROGRESS", 12L, 7L),
                issue(4L, 2L, "STORY", "IN_PROGRESS", 12L, 7L));

        IssueQueryDTO query = new IssueQueryDTO();
        query.setProjectId(1L);
        query.setIssueType("STORY");
        query.setStatus("IN_PROGRESS");
        query.setAssigneeId(12L);
        query.setSprintId(7L);

        List<PmIssue> result = IssueQueryFilter.apply(issues, query);

        assertEquals(1, result.size());
        assertEquals(3L, result.get(0).getIssueId());
    }

    @Test
    void filtersBugIssuesOnly() {
        List<PmIssue> issues = List.of(
                issue(1L, 1L, "BUG", "TODO", 11L, null),
                issue(2L, 1L, "STORY", "TODO", 11L, null),
                issue(3L, 1L, "TASK", "TODO", 11L, null),
                issue(4L, 2L, "BUG", "DONE", 11L, null));

        IssueQueryDTO query = new IssueQueryDTO();
        query.setProjectId(1L);
        query.setIssueType("BUG");

        List<PmIssue> result = IssueQueryFilter.apply(issues, query);

        assertEquals(1, result.size());
        assertEquals(1L, result.get(0).getIssueId());
    }

    @Test
    void returnsEmptyWhenIssueListIsNull() {
        assertTrue(IssueQueryFilter.apply(null, new IssueQueryDTO()).isEmpty());
    }

    private PmIssue issue(Long issueId, Long projectId, String issueType, String status,
                          Long assigneeId, Long sprintId) {
        PmIssue issue = new PmIssue();
        issue.setIssueId(issueId);
        issue.setProjectId(projectId);
        issue.setIssueType(issueType);
        issue.setStatus(status);
        issue.setAssigneeId(assigneeId);
        issue.setSprintId(sprintId);
        return issue;
    }
}
