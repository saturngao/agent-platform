package com.aip.platform.wiki.support;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.entity.WikiPage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 文档类型校验与 AST 页面只读守卫单测（不启动 Spring、不连库）。
 */
class DocTypeGuardTest {

    private final DocTypeGuard guard = new DocTypeGuard();

    /* ------------------------- 合法文档类型 ------------------------- */

    @Test
    void acceptsAllLegalDocTypes() {
        assertEquals("PRD", guard.requireDocType("PRD"));
        assertEquals("PLAN", guard.requireDocType("PLAN"));
        assertEquals("MEETING", guard.requireDocType("MEETING"));
        assertEquals("CODE", guard.requireDocType("CODE"));
    }

    @Test
    void normalizesWhitespaceAndCase() {
        assertEquals("PRD", guard.requireDocType(" prd "));
        assertEquals("MEETING", guard.requireDocType("meeting"));
    }

    /* ------------------------- 非法文档类型 ------------------------- */

    @Test
    void rejectsMissingDocType() {
        BusinessException e = assertThrows(BusinessException.class, () -> guard.requireDocType(null));

        assertTrue(e.getMessage().contains("文档类型不合法"));
    }

    @Test
    void rejectsBlankDocType() {
        assertThrows(BusinessException.class, () -> guard.requireDocType("   "));
    }

    @Test
    void rejectsIllegalDocType() {
        BusinessException e = assertThrows(BusinessException.class, () -> guard.requireDocType("WIKI"));

        assertTrue(e.getMessage().contains("文档类型不合法"));
    }

    /* ------------------------- AST 页面只读 ------------------------- */

    @Test
    void rejectsManualUpdateOnAstPage() {
        WikiPage page = page("AST");

        BusinessException e = assertThrows(BusinessException.class, () -> guard.assertManualEditable(page));

        assertTrue(e.getMessage().contains("该页面由 AST 生成"));
    }

    @Test
    void rejectsManualUpdateOnAstSourceType() {
        assertThrows(BusinessException.class, () -> guard.assertManualEditable("AST"));
    }

    @Test
    void allowsManualUpdateOnManualPage() {
        assertDoesNotThrow(() -> guard.assertManualEditable(page("MANUAL")));
    }

    @Test
    void rejectsUpdateOnMissingPage() {
        assertThrows(BusinessException.class, () -> guard.assertManualEditable((WikiPage) null));
    }

    @Test
    void manualSourceTypeIsManual() {
        assertEquals("MANUAL", guard.manualSourceType());
    }

    private WikiPage page(String sourceType) {
        WikiPage page = new WikiPage();
        page.setPageId(1L);
        page.setSpaceId(10L);
        page.setParentId(0L);
        page.setTitle("页面");
        page.setDocType("CODE");
        page.setSourceType(sourceType);
        page.setDelFlag(0);
        return page;
    }
}
