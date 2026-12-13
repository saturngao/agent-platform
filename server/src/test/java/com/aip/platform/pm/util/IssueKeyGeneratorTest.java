package com.aip.platform.pm.util;

import com.aip.platform.common.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IssueKeyGeneratorTest {

    @Test
    void generatesNormalizedProjectIssueKey() {
        assertEquals("PROJ-1", IssueKeyGenerator.generate("proj", 1L));
        assertEquals("PROJ-42", IssueKeyGenerator.generate(" PROJ ", 42L));
    }

    @Test
    void rejectsInvalidProjectKey() {
        assertThrows(BusinessException.class, () -> IssueKeyGenerator.generate("P!", 1L));
        assertThrows(BusinessException.class, () -> IssueKeyGenerator.generate("A", 1L));
    }

    @Test
    void requiresPositiveIssueNumber() {
        assertThrows(BusinessException.class, () -> IssueKeyGenerator.generate("PROJ", 0L));
        assertThrows(BusinessException.class, () -> IssueKeyGenerator.generate("PROJ", -1L));
    }

    @Test
    void differentIssueNumbersProduceDifferentKeys() {
        assertNotEquals(IssueKeyGenerator.generate("PROJ", 1L), IssueKeyGenerator.generate("PROJ", 2L));
    }
}
