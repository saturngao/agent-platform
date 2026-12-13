package com.aip.platform.pm.util;

import com.aip.platform.common.BusinessException;
import com.aip.platform.pm.entity.PmIssueLink;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IssueLinkCycleDetectorTest {

    @Test
    void acceptsRelatesDuplicatesAndNonCyclicBlocks() {
        assertDoesNotThrow(() -> IssueLinkCycleDetector.validate(1L, 2L, "relates", List.of()));
        assertDoesNotThrow(() -> IssueLinkCycleDetector.validate(1L, 2L, "duplicates", List.of()));
        assertDoesNotThrow(() -> IssueLinkCycleDetector.validate(1L, 2L, "blocks", List.of(link(1L, 3L, "blocks"))));
    }

    @Test
    void rejectsSelfLinkAndUnknownType() {
        assertThrows(BusinessException.class, () -> IssueLinkCycleDetector.validate(1L, 1L, "relates", List.of()));
        assertThrows(BusinessException.class, () -> IssueLinkCycleDetector.validate(1L, 2L, "unknown", List.of()));
    }

    @Test
    void rejectsDuplicateLinkOfSameType() {
        List<PmIssueLink> existing = List.of(link(1L, 2L, "relates"));

        assertThrows(BusinessException.class, () -> IssueLinkCycleDetector.validate(1L, 2L, "relates", existing));
        assertDoesNotThrow(() -> IssueLinkCycleDetector.validate(1L, 2L, "duplicates", existing));
    }

    @Test
    void rejectsBlocksCycle() {
        List<PmIssueLink> existing = List.of(
                link(1L, 2L, "blocks"),
                link(2L, 3L, "blocks"));

        assertThrows(BusinessException.class, () -> IssueLinkCycleDetector.validate(3L, 1L, "blocks", existing));
    }

    private PmIssueLink link(Long from, Long to, String type) {
        PmIssueLink link = new PmIssueLink();
        link.setFromIssueId(from);
        link.setToIssueId(to);
        link.setLinkType(type);
        link.setDelFlag(0);
        return link;
    }
}
