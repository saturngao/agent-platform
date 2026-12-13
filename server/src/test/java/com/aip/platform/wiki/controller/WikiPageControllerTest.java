package com.aip.platform.wiki.controller;

import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.common.R;
import com.aip.platform.wiki.dto.WikiPageCreateDTO;
import com.aip.platform.wiki.dto.WikiPageMoveDTO;
import com.aip.platform.wiki.dto.WikiPageOrderDTO;
import com.aip.platform.wiki.dto.WikiPageQueryDTO;
import com.aip.platform.wiki.dto.WikiPageUpdateDTO;
import com.aip.platform.wiki.entity.WikiPage;
import com.aip.platform.wiki.service.IWikiPageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 页面接口单测：JUnit 5 + Mockito，不启动 Spring 上下文。
 */
@ExtendWith(MockitoExtension.class)
class WikiPageControllerTest {

    @Mock
    private IWikiPageService pageService;

    private WikiPageController controller;

    @BeforeEach
    void setUp() {
        controller = new WikiPageController(pageService);
    }

    @Test
    void listTreeAndDetailForwardToService() {
        WikiPage page = new WikiPage();
        page.setPageId(1L);
        page.setTitle("需求文档");
        PageResult<WikiPage> pageResult = PageResult.of(List.of(page), 1, 1, 10);
        when(pageService.selectPage(any(PageQuery.class), any(WikiPageQueryDTO.class))).thenReturn(pageResult);
        when(pageService.listTree(10L)).thenReturn(List.of(page));
        when(pageService.getPage(1L)).thenReturn(page);

        R<PageResult<WikiPage>> list = controller.list(new WikiPageQueryDTO(), new PageQuery());
        R<List<WikiPage>> tree = controller.tree(10L);
        R<WikiPage> detail = controller.detail(1L);

        assertEquals(200, list.getCode());
        assertEquals(1, list.getData().getRows().size());
        assertEquals(1, tree.getData().size());
        assertEquals(1L, detail.getData().getPageId());
    }

    @Test
    void writeMethodsForwardToService() {
        WikiPageCreateDTO create = new WikiPageCreateDTO();
        create.setSpaceId(10L);
        create.setTitle("需求文档");
        create.setDocType("PRD");
        when(pageService.createPage(create)).thenReturn(7L);

        WikiPageUpdateDTO update = new WikiPageUpdateDTO();
        update.setPageId(7L);
        update.setTitle("需求文档 v2");

        WikiPageMoveDTO move = new WikiPageMoveDTO();
        move.setPageId(7L);
        move.setParentId(0L);

        WikiPageOrderDTO order = new WikiPageOrderDTO();
        order.setParentId(0L);
        order.setPageIds(List.of(7L, 8L));

        assertEquals(7L, controller.add(create).getData());
        assertEquals(200, controller.edit(update).getCode());
        assertEquals(200, controller.move(move).getCode());
        assertEquals(200, controller.order(order).getCode());
        assertEquals(200, controller.remove(7L).getCode());

        verify(pageService).updatePage(update);
        verify(pageService).movePage(move);
        verify(pageService).orderPages(order);
        verify(pageService).deletePage(7L);
    }

    @Test
    void writeMethodsCarryExpectedPermissionCodes() throws Exception {
        RequestMapping mapping = WikiPageController.class.getAnnotation(RequestMapping.class);
        assertNotNull(mapping);
        assertArrayEquals(new String[]{"/api/wiki/page"}, mapping.value());

        assertPermission("add", new Class<?>[]{WikiPageCreateDTO.class}, "wiki:doc:add");
        assertPermission("edit", new Class<?>[]{WikiPageUpdateDTO.class}, "wiki:doc:edit");
        assertPermission("move", new Class<?>[]{WikiPageMoveDTO.class}, "wiki:doc:edit");
        assertPermission("order", new Class<?>[]{WikiPageOrderDTO.class}, "wiki:doc:edit");
        assertPermission("remove", new Class<?>[]{Long.class}, "wiki:doc:remove");
    }

    @Test
    void queryMethodsCarryNoPermissionAnnotation() throws Exception {
        assertNull(WikiPageController.class
                .getMethod("list", WikiPageQueryDTO.class, PageQuery.class)
                .getAnnotation(PreAuthorize.class));
        assertNull(WikiPageController.class
                .getMethod("tree", Long.class)
                .getAnnotation(PreAuthorize.class));
        assertNull(WikiPageController.class
                .getMethod("detail", Long.class)
                .getAnnotation(PreAuthorize.class));
    }

    private void assertPermission(String methodName, Class<?>[] parameterTypes, String expected) throws Exception {
        Method method = WikiPageController.class.getMethod(methodName, parameterTypes);
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, methodName + " missing @PreAuthorize");
        assertEquals("@permissionChecker.has('" + expected + "')", annotation.value());
    }
}
