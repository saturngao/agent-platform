package com.aip.platform.pm.util;

import com.aip.platform.common.BusinessException;
import com.aip.platform.pm.entity.PmIssue;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BacklogOrderApplierTest {

    @Test
    void appliesSubmittedOrderWithoutChangingParent() {
        PmIssue first = issue(1L, 1L, 5, 100L);
        PmIssue second = issue(2L, 1L, 9, 200L);
        PmIssue third = issue(3L, 1L, 0, null);

        List<PmIssue> result = BacklogOrderApplier.apply(
                List.of(first, second, third), 1L, List.of(3L, 1L, 2L));

        assertEquals(List.of(3L, 1L, 2L), result.stream().map(PmIssue::getIssueId).toList());
        assertEquals(List.of(0, 1, 2), result.stream().map(PmIssue::getBacklogOrder).toList());
        assertEquals(100L, result.get(1).getParentIssueId());
        assertEquals(200L, result.get(2).getParentIssueId());
    }

    @Test
    void rejectsIssueFromAnotherProject() {
        List<PmIssue> issues = List.of(
                issue(1L, 1L, 0, null),
                issue(2L, 2L, 0, null));

        assertThrows(BusinessException.class, () -> BacklogOrderApplier.apply(
                issues, 1L, List.of(1L, 2L)));
    }

    @Test
    void rejectsUnknownIssueId() {
        List<PmIssue> issues = List.of(issue(1L, 1L, 0, null));

        assertThrows(BusinessException.class, () -> BacklogOrderApplier.apply(
                issues, 1L, List.of(1L, 99L)));
    }

    private PmIssue issue(Long issueId, Long projectId, Integer backlogOrder, Long parentIssueId) {
        PmIssue issue = new PmIssue();
        issue.setIssueId(issueId);
        issue.setProjectId(projectId);
        issue.setBacklogOrder(backlogOrder);
        issue.setParentIssueId(parentIssueId);
        return issue;
    }
}
