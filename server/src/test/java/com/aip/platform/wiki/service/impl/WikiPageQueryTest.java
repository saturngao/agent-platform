package com.aip.platform.wiki.service.impl;

import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.wiki.dto.WikiPageQueryDTO;
import com.aip.platform.wiki.entity.WikiPage;
import com.aip.platform.wiki.mapper.WikiAttachmentMapper;
import com.aip.platform.wiki.mapper.WikiPageMapper;
import com.aip.platform.wiki.mapper.WikiSpaceMapper;
import com.aip.platform.wiki.support.DocTypeGuard;
import com.aip.platform.wiki.support.PageOrderApplier;
import com.aip.platform.wiki.support.PageTreeValidator;
import com.aip.platform.wiki.support.WikiPageQueryFilter;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 页面结构化查询（组合过滤 + 分页）单测：不启动 Spring、不连库。
 */
@ExtendWith(MockitoExtension.class)
class WikiPageQueryTest {

    @Mock
    private WikiPageMapper pageMapper;

    @Mock
    private WikiSpaceMapper spaceMapper;

    @Mock
    private WikiAttachmentMapper attachmentMapper;

    private WikiPageServiceImpl service;

    private final WikiPageQueryFilter filter = new WikiPageQueryFilter();

    @BeforeEach
    void setUp() {
        service = new WikiPageServiceImpl(spaceMapper, new PageTreeValidator(), new PageOrderApplier(),
                new DocTypeGuard(), new WikiPageQueryFilter(), attachmentMapper);
        ReflectionTestUtils.setField(service, "baseMapper", pageMapper);
    }

    /* ------------------------- 组合过滤语义 ------------------------- */

    @Test
    void filterReturnsOnlyPagesMatchingAllConditions() {
        List<WikiPage> pages = List.of(
                page(1L, 10L, "需求文档", "PRD", "MANUAL"),
                page(2L, 10L, "需求文档二期", "PRD", "MANUAL"),
                page(3L, 10L, "需求文档", "PRD", "AST"),
                page(4L, 20L, "需求文档", "PRD", "MANUAL"),
                page(5L, 10L, "需求文档", "PLAN", "MANUAL"));

        WikiPageQueryDTO query = new WikiPageQueryDTO();
        query.setSpaceId(10L);
        query.setDocType("PRD");
        query.setSourceType("MANUAL");
        query.setTitle("需求文档");

        List<WikiPage> matched = filter.filter(pages, query);

        assertEquals(List.of(1L, 2L), matched.stream().map(WikiPage::getPageId).toList());
    }

    @Test
    void emptyConditionsDoNotFilter() {
        List<WikiPage> pages = List.of(
                page(1L, 10L, "A", "PRD", "MANUAL"),
                page(2L, 20L, "B", "PLAN", "AST"));

        WikiPageQueryDTO query = new WikiPageQueryDTO();
        query.setTitle("   ");

        assertEquals(2, filter.filter(pages, query).size());
        assertEquals(2, filter.filter(pages, null).size());
    }

    @Test
    void singleConditionFiltersIndependently() {
        List<WikiPage> pages = List.of(
                page(1L, 10L, "A", "PRD", "MANUAL"),
                page(2L, 20L, "B", "PLAN", "AST"));

        WikiPageQueryDTO bySource = new WikiPageQueryDTO();
        bySource.setSourceType("AST");
        assertEquals(List.of(2L), filter.filter(pages, bySource).stream().map(WikiPage::getPageId).toList());

        WikiPageQueryDTO byTitle = new WikiPageQueryDTO();
        byTitle.setTitle("A");
        assertEquals(List.of(1L), filter.filter(pages, byTitle).stream().map(WikiPage::getPageId).toList());
    }

    /* ------------------------- 分页结果 ------------------------- */

    @Test
    void selectPageReturnsPaginationFields() {
        Page<WikiPage> page = new Page<>(2, 2);
        page.setRecords(List.of(page(3L, 10L, "C", "PRD", "MANUAL"),
                page(4L, 10L, "D", "PRD", "MANUAL")));
        page.setTotal(5);
        when(pageMapper.selectPageByQuery(any(IPage.class), any(WikiPageQueryDTO.class))).thenReturn(page);

        PageQuery pageQuery = new PageQuery();
        pageQuery.setPageNum(2L);
        pageQuery.setPageSize(2L);

        PageResult<WikiPage> result = service.selectPage(pageQuery, new WikiPageQueryDTO());

        assertEquals(2, result.getRows().size());
        assertEquals(5, result.getTotal());
        assertEquals(2, result.getPageNum());
        assertEquals(2, result.getPageSize());
        assertEquals(3, result.getTotalPages());
    }

    @Test
    void selectPageNormalizesBlankConditionsToNoFilter() {
        Page<WikiPage> page = new Page<>(1, 10);
        page.setRecords(List.of());
        page.setTotal(0);
        when(pageMapper.selectPageByQuery(any(IPage.class), any(WikiPageQueryDTO.class))).thenReturn(page);

        WikiPageQueryDTO params = new WikiPageQueryDTO();
        params.setSpaceId(10L);
        params.setDocType("  ");
        params.setSourceType("");
        params.setTitle("   ");

        service.selectPage(new PageQuery(), params);

        ArgumentCaptor<WikiPageQueryDTO> captor = ArgumentCaptor.forClass(WikiPageQueryDTO.class);
        verify(pageMapper).selectPageByQuery(any(IPage.class), captor.capture());
        WikiPageQueryDTO passed = captor.getValue();
        assertEquals(10L, passed.getSpaceId());
        assertNull(passed.getDocType());
        assertNull(passed.getSourceType());
        assertNull(passed.getTitle());
    }

    @Test
    void selectPageForwardsNormalizedConditions() {
        Page<WikiPage> page = new Page<>(1, 10);
        page.setRecords(List.of(page(1L, 10L, "需求", "PRD", "MANUAL")));
        page.setTotal(1);
        when(pageMapper.selectPageByQuery(any(IPage.class), any(WikiPageQueryDTO.class))).thenReturn(page);

        WikiPageQueryDTO params = new WikiPageQueryDTO();
        params.setSpaceId(10L);
        params.setDocType(" prd ");
        params.setSourceType("manual");
        params.setTitle(" 需求 ");

        PageResult<WikiPage> result = service.selectPage(new PageQuery(), params);

        ArgumentCaptor<WikiPageQueryDTO> captor = ArgumentCaptor.forClass(WikiPageQueryDTO.class);
        verify(pageMapper).selectPageByQuery(any(IPage.class), captor.capture());
        WikiPageQueryDTO passed = captor.getValue();
        assertEquals("PRD", passed.getDocType());
        assertEquals("MANUAL", passed.getSourceType());
        assertEquals("需求", passed.getTitle());
        assertTrue(result.getRows().size() == 1);
    }

    private WikiPage page(Long pageId, Long spaceId, String title, String docType, String sourceType) {
        WikiPage page = new WikiPage();
        page.setPageId(pageId);
        page.setSpaceId(spaceId);
        page.setParentId(0L);
        page.setTitle(title);
        page.setDocType(docType);
        page.setSourceType(sourceType);
        page.setSortOrder(0);
        page.setDelFlag(0);
        return page;
    }
}
