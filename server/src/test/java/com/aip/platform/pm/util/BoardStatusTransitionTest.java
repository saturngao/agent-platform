package com.aip.platform.pm.util;

import com.aip.platform.common.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BoardStatusTransitionTest {

    @Test
    void supportsAllFourBoardColumns() {
        assertEquals("TODO", BoardStatusTransition.apply("TODO", "TODO"));
        assertEquals("IN_PROGRESS", BoardStatusTransition.apply("TODO", "IN_PROGRESS"));
        assertEquals("IN_REVIEW", BoardStatusTransition.apply("IN_PROGRESS", "IN_REVIEW"));
        assertEquals("DONE", BoardStatusTransition.apply("IN_REVIEW", "DONE"));
        assertEquals("TODO", BoardStatusTransition.apply("DONE", "TODO"));
    }

    @Test
    void rejectsUnknownTargetColumn() {
        assertThrows(BusinessException.class, () -> BoardStatusTransition.apply("TODO", "BLOCKED"));
        assertThrows(BusinessException.class, () -> BoardStatusTransition.apply("UNKNOWN", "DONE"));
    }
}
