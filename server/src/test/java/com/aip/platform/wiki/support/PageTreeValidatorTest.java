package com.aip.platform.wiki.support;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.entity.WikiPage;
import com.aip.platform.wiki.entity.WikiSpace;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 页面树约束纯逻辑单测（不启动 Spring、不连库）。
 */
class PageTreeValidatorTest {

    private final PageTreeValidator validator = new PageTreeValidator();

    /* ------------------------- 同级同名 ------------------------- */

    @Test
    void rejectsSiblingWithSameTitle() {
        List<WikiPage> pages = List.of(
                page(1L, 10L, 0L, "需求文档", 0),
                page(2L, 10L, 0L, "会议纪要", 0));

        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.assertNoSiblingDuplicate(pages, 0L, "需求文档", null));

        assertTrue(e.getMessage().contains("同级已存在同名页面"));
    }

    @Test
    void rejectsSiblingWithSameTitleUnderSameParent() {
        List<WikiPage> pages = List.of(
                page(1L, 10L, 0L, "根", 0),
                page(2L, 10L, 1L, "方案", 0),
                page(3L, 10L, 1L, "方案", 1));

        assertThrows(BusinessException.class,
                () -> validator.assertNoSiblingDuplicate(pages, 1L, "方案", null));
    }

    @Test
    void allowsSameTitleUnderDifferentParent() {
        List<WikiPage> pages = List.of(
                page(1L, 10L, 0L, "方案", 0),
                page(2L, 10L, 1L, "方案", 0));

        assertDoesNotThrow(() -> validator.assertNoSiblingDuplicate(pages, 2L, "方案", null));
    }

    @Test
    void allowsSameTitleWhenRenamingPageItself() {
        List<WikiPage> pages = List.of(page(1L, 10L, 0L, "方案", 0));

        assertDoesNotThrow(() -> validator.assertNoSiblingDuplicate(pages, 0L, "方案", 1L));
    }

    @Test
    void ignoresDeletedSiblingWithSameTitle() {
        List<WikiPage> pages = List.of(page(1L, 10L, 0L, "方案", 2));

        assertDoesNotThrow(() -> validator.assertNoSiblingDuplicate(pages, 0L, "方案", null));
    }

    /* ------------------------- 父页面跨空间 ------------------------- */

    @Test
    void rejectsParentFromAnotherSpace() {
        WikiPage parent = page(5L, 99L, 0L, "别的空间页面", 0);

        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.assertParentInSameSpace(parent, 10L));

        assertTrue(e.getMessage().contains("父页面不属于该空间"));
    }

    @Test
    void rejectsMissingParent() {
        assertThrows(BusinessException.class, () -> validator.assertParentInSameSpace(null, 10L));
    }

    @Test
    void acceptsParentFromSameSpace() {
        WikiPage parent = page(5L, 10L, 0L, "同空间页面", 0);

        assertDoesNotThrow(() -> validator.assertParentInSameSpace(parent, 10L));
    }

    /* ------------------------- 移动环路 ------------------------- */

    @Test
    void rejectsMoveToItself() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.assertMoveAllowed(1L, 1L, resolver(Map.of(1L, 0L))));

        assertTrue(e.getMessage().contains("父页面不合法"));
    }

    @Test
    void rejectsMoveToDirectChild() {
        // 1 -> 2 -> 3，把 1 移到 2 之下
        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.assertMoveAllowed(1L, 2L, resolver(Map.of(1L, 0L, 2L, 1L, 3L, 2L))));

        assertTrue(e.getMessage().contains("环路"));
    }

    @Test
    void rejectsMoveToDeepDescendant() {
        // 1 -> 2 -> 3 -> 4，把 1 移到 4 之下
        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.assertMoveAllowed(1L, 4L,
                        resolver(Map.of(1L, 0L, 2L, 1L, 3L, 2L, 4L, 3L))));

        assertTrue(e.getMessage().contains("环路"));
    }

    @Test
    void allowsMoveToRoot() {
        assertDoesNotThrow(() -> validator.assertMoveAllowed(1L, 0L,
                resolver(Map.of(1L, 2L, 2L, 0L))));
    }

    @Test
    void allowsMoveToUnrelatedPage() {
        // 1 与 5 互不为祖先
        assertDoesNotThrow(() -> validator.assertMoveAllowed(1L, 5L,
                resolver(Map.of(1L, 2L, 2L, 0L, 5L, 6L, 6L, 0L))));
    }

    @Test
    void terminatesOnPreExistingAncestorCycle() {
        // 既有数据成环：7 -> 8 -> 7，回溯必须终止而不是死循环
        assertDoesNotThrow(() -> validator.assertMoveAllowed(1L, 7L,
                resolver(Map.of(1L, 0L, 7L, 8L, 8L, 7L))));
    }

    /* ------------------------- 删除保护 ------------------------- */

    @Test
    void rejectsDeletingPageWithChildren() {
        List<WikiPage> pages = List.of(
                page(1L, 10L, 0L, "父", 0),
                page(2L, 10L, 1L, "子", 0));

        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.assertPageHasNoChildren(pages, 1L));

        assertTrue(e.getMessage().contains("子页面"));
    }

    @Test
    void allowsDeletingLeafPage() {
        List<WikiPage> pages = List.of(
                page(1L, 10L, 0L, "父", 0),
                page(2L, 10L, 1L, "子", 0));

        assertDoesNotThrow(() -> validator.assertPageHasNoChildren(pages, 2L));
    }

    @Test
    void ignoresDeletedChildrenWhenDeletingPage() {
        List<WikiPage> pages = List.of(page(2L, 10L, 1L, "子", 2));

        assertDoesNotThrow(() -> validator.assertPageHasNoChildren(pages, 1L));
    }

    @Test
    void rejectsDeletingSpaceWithPages() {
        List<WikiPage> pages = List.of(page(1L, 10L, 0L, "页面", 0));

        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.assertSpaceHasNoPages(pages));

        assertTrue(e.getMessage().contains("页面"));
    }

    @Test
    void allowsDeletingEmptySpace() {
        assertDoesNotThrow(() -> validator.assertSpaceHasNoPages(List.of()));
    }

    @Test
    void ignoresDeletedPagesWhenDeletingSpace() {
        assertDoesNotThrow(() -> validator.assertSpaceHasNoPages(
                List.of(page(1L, 10L, 0L, "页面", 2))));
    }

    /* ------------------------- 空间可用性 ------------------------- */

    @Test
    void rejectsPageInMissingSpace() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.assertSpaceAvailable(null));

        assertTrue(e.getMessage().contains("空间不可用"));
    }

    @Test
    void rejectsPageInDisabledSpace() {
        WikiSpace space = new WikiSpace();
        space.setSpaceId(10L);
        space.setStatus(1);
        space.setDelFlag(0);

        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.assertSpaceAvailable(space));

        assertTrue(e.getMessage().contains("空间不可用"));
    }

    @Test
    void rejectsPageInDeletedSpace() {
        WikiSpace space = new WikiSpace();
        space.setSpaceId(10L);
        space.setStatus(0);
        space.setDelFlag(2);

        assertThrows(BusinessException.class, () -> validator.assertSpaceAvailable(space));
    }

    @Test
    void acceptsPageInActiveSpace() {
        WikiSpace space = new WikiSpace();
        space.setSpaceId(10L);
        space.setStatus(0);
        space.setDelFlag(0);

        assertDoesNotThrow(() -> validator.assertSpaceAvailable(space));
    }

    /* ------------------------- 辅助 ------------------------- */

    private WikiPage page(Long pageId, Long spaceId, Long parentId, String title, Integer delFlag) {
        WikiPage page = new WikiPage();
        page.setPageId(pageId);
        page.setSpaceId(spaceId);
        page.setParentId(parentId);
        page.setTitle(title);
        page.setDocType("PRD");
        page.setSourceType("MANUAL");
        page.setSortOrder(0);
        page.setDelFlag(delFlag);
        return page;
    }

    private java.util.function.Function<Long, Long> resolver(Map<Long, Long> parentIds) {
        Map<Long, Long> copy = new HashMap<>(parentIds);
        return id -> copy.get(id);
    }

    @Test
    void keepsRootParentIdConstantAtZero() {
        assertEquals(0L, PageTreeValidator.ROOT_PARENT_ID);
    }
}
