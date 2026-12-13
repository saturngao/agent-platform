package com.aip.platform.pm.util;

import com.aip.platform.common.BusinessException;
import com.aip.platform.pm.entity.PmIssue;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SprintCompletionPolicyTest {

    @Test
    void allowsValidStatusTransitionsAndRejectsInvalidOnes() {
        assertDoesNotThrow(() -> SprintCompletionPolicy.validateTransition("PLANNED", "ACTIVE"));
        assertDoesNotThrow(() -> SprintCompletionPolicy.validateTransition("ACTIVE", "COMPLETED"));
        assertThrows(BusinessException.class, () -> SprintCompletionPolicy.validateTransition("COMPLETED", "ACTIVE"));
        assertThrows(BusinessException.class, () -> SprintCompletionPolicy.validateTransition("PLANNED", "COMPLETED"));
    }

    @Test
    void rejectsEndDateBeforeStartDate() {
        assertDoesNotThrow(() -> SprintCompletionPolicy.validateDates(
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 15)));
        assertThrows(BusinessException.class, () -> SprintCompletionPolicy.validateDates(
                LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 1)));
    }

    @Test
    void completionReturnsUnfinishedIssuesToBacklogAndKeepsStatus() {
        List<PmIssue> issues = List.of(
                issue(1L, 9L, "TODO"),
                issue(2L, 9L, "IN_PROGRESS"),
                issue(3L, 9L, "DONE"));

        List<PmIssue> unfinished = SprintCompletionPolicy.applyCompletion(issues);

        assertEquals(2, unfinished.size());
        assertEquals(1L, unfinished.get(0).getIssueId());
        assertEquals("TODO", unfinished.get(0).getStatus());
        assertEquals(2L, unfinished.get(1).getIssueId());
        assertEquals("IN_PROGRESS", unfinished.get(1).getStatus());
        assertTrue(unfinished.stream().allMatch(issue -> issue.getSprintId() == null));
        assertNull(unfinished.get(0).getSprintId());
    }

    private PmIssue issue(Long issueId, Long sprintId, String status) {
        PmIssue issue = new PmIssue();
        issue.setIssueId(issueId);
        issue.setSprintId(sprintId);
        issue.setStatus(status);
        return issue;
    }
}
