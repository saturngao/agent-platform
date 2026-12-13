package com.aip.platform.wiki.support;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.entity.WikiPage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 同级页面排序纯逻辑单测（不启动 Spring、不连库）。
 */
class PageOrderApplierTest {

    private final PageOrderApplier applier = new PageOrderApplier();

    @Test
    void appliesSubmittedOrderToSiblingPages() {
        List<WikiPage> pages = List.of(
                page(1L, 0L, 5),
                page(2L, 0L, 9),
                page(3L, 0L, 0));

        List<WikiPage> ordered = applier.apply(pages, 0L, List.of(3L, 1L, 2L));

        assertEquals(List.of(3L, 1L, 2L), ordered.stream().map(WikiPage::getPageId).toList());
        assertEquals(List.of(0, 1, 2), ordered.stream().map(WikiPage::getSortOrder).toList());
    }

    @Test
    void appliesSubmittedOrderUnderNonRootParent() {
        List<WikiPage> pages = List.of(
                page(11L, 7L, 0),
                page(12L, 7L, 1));

        List<WikiPage> ordered = applier.apply(pages, 7L, List.of(12L, 11L));

        assertEquals(List.of(12L, 11L), ordered.stream().map(WikiPage::getPageId).toList());
        assertEquals(List.of(0, 1), ordered.stream().map(WikiPage::getSortOrder).toList());
    }

    @Test
    void rejectsPageFromAnotherParent() {
        List<WikiPage> pages = List.of(
                page(1L, 0L, 0),
                page(2L, 9L, 0));

        BusinessException e = assertThrows(BusinessException.class,
                () -> applier.apply(pages, 0L, List.of(1L, 2L)));

        assertTrue(e.getMessage().contains("不属于该父页面"));
    }

    @Test
    void rejectsUnknownPageId() {
        List<WikiPage> pages = List.of(page(1L, 0L, 0));

        assertThrows(BusinessException.class, () -> applier.apply(pages, 0L, List.of(1L, 99L)));
    }

    @Test
    void rejectsDuplicatedPageId() {
        List<WikiPage> pages = List.of(page(1L, 0L, 0), page(2L, 0L, 0));

        assertThrows(BusinessException.class, () -> applier.apply(pages, 0L, List.of(1L, 1L)));
    }

    @Test
    void rejectsDeletedPage() {
        List<WikiPage> pages = List.of(page(1L, 0L, 0), deletedPage(2L, 0L));

        assertThrows(BusinessException.class, () -> applier.apply(pages, 0L, List.of(1L, 2L)));
    }

    @Test
    void rejectsEmptyOrderedIds() {
        List<WikiPage> pages = List.of(page(1L, 0L, 0));

        assertThrows(BusinessException.class, () -> applier.apply(pages, 0L, List.of()));
    }

    @Test
    void rejectsNullParentId() {
        List<WikiPage> pages = List.of(page(1L, 0L, 0));

        assertThrows(BusinessException.class, () -> applier.apply(pages, null, List.of(1L)));
    }

    @Test
    void doesNotChangeParentRelation() {
        List<WikiPage> pages = List.of(
                page(1L, 7L, 3),
                page(2L, 7L, 4),
                page(3L, 7L, 5));

        List<WikiPage> ordered = applier.apply(pages, 7L, List.of(2L, 3L, 1L));

        assertEquals(List.of(7L, 7L, 7L), ordered.stream().map(WikiPage::getParentId).toList());
        assertEquals(List.of(10L, 10L, 10L), ordered.stream().map(WikiPage::getSpaceId).toList());
        assertEquals(List.of("B", "C", "A"), ordered.stream().map(WikiPage::getTitle).toList());
    }

    private WikiPage page(Long pageId, Long parentId, Integer sortOrder) {
        WikiPage page = new WikiPage();
        page.setPageId(pageId);
        page.setSpaceId(10L);
        page.setParentId(parentId);
        page.setTitle(pageId == 1L ? "A" : pageId == 2L ? "B" : "C");
        page.setDocType("PRD");
        page.setSourceType("MANUAL");
        page.setSortOrder(sortOrder);
        page.setDelFlag(0);
        return page;
    }

    private WikiPage deletedPage(Long pageId, Long parentId) {
        WikiPage page = page(pageId, parentId, 0);
        page.setDelFlag(2);
        return page;
    }
}
