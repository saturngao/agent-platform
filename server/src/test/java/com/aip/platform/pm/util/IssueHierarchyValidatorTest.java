package com.aip.platform.pm.util;

import com.aip.platform.common.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IssueHierarchyValidatorTest {

    @Test
    void epicCanBeRootIssue() {
        assertDoesNotThrow(() -> IssueHierarchyValidator.validate("EPIC", null, null));
    }

    @Test
    void storyRequiresEpicParent() {
        assertDoesNotThrow(() -> IssueHierarchyValidator.validate("STORY", "EPIC", null));
        assertThrows(BusinessException.class, () -> IssueHierarchyValidator.validate("STORY", null, null));
        assertThrows(BusinessException.class, () -> IssueHierarchyValidator.validate("STORY", "STORY", null));
    }

    @Test
    void taskRequiresStoryParent() {
        assertDoesNotThrow(() -> IssueHierarchyValidator.validate("TASK", "STORY", null));
        assertThrows(BusinessException.class, () -> IssueHierarchyValidator.validate("TASK", "EPIC", null));
        assertThrows(BusinessException.class, () -> IssueHierarchyValidator.validate("TASK", null, null));
    }

    @Test
    void bugRequiresSeverityAndCanAttachToStoryOrTask() {
        assertDoesNotThrow(() -> IssueHierarchyValidator.validate("BUG", "STORY", "MAJOR"));
        assertDoesNotThrow(() -> IssueHierarchyValidator.validate("BUG", "TASK", "CRITICAL"));
        assertThrows(BusinessException.class, () -> IssueHierarchyValidator.validate("BUG", "STORY", null));
    }

    @Test
    void rejectsUnknownIssueTypeOrSeverity() {
        assertThrows(BusinessException.class, () -> IssueHierarchyValidator.validate("SPRINT", null, null));
        assertThrows(BusinessException.class, () -> IssueHierarchyValidator.validate("BUG", "STORY", "UNKNOWN"));
    }
}
