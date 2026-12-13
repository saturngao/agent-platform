package com.aip.platform.wiki.controller;

import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.common.R;
import com.aip.platform.wiki.dto.WikiSpaceCreateDTO;
import com.aip.platform.wiki.dto.WikiSpaceQueryDTO;
import com.aip.platform.wiki.dto.WikiSpaceUpdateDTO;
import com.aip.platform.wiki.entity.WikiSpace;
import com.aip.platform.wiki.service.IWikiSpaceService;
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
 * 空间接口单测：JUnit 5 + Mockito，不启动 Spring 上下文。
 */
@ExtendWith(MockitoExtension.class)
class WikiSpaceControllerTest {

    @Mock
    private IWikiSpaceService spaceService;

    private WikiSpaceController controller;

    @BeforeEach
    void setUp() {
        controller = new WikiSpaceController(spaceService);
    }

    @Test
    void listAndDetailForwardToService() {
        WikiSpace space = new WikiSpace();
        space.setSpaceId(1L);
        space.setSpaceCode("PRD");
        PageResult<WikiSpace> page = PageResult.of(List.of(space), 1, 1, 10);
        when(spaceService.selectSpacePage(any(PageQuery.class), any(WikiSpaceQueryDTO.class))).thenReturn(page);
        when(spaceService.getSpace(1L)).thenReturn(space);

        R<PageResult<WikiSpace>> list = controller.list(new WikiSpaceQueryDTO(), new PageQuery());
        R<WikiSpace> detail = controller.detail(1L);

        assertEquals(200, list.getCode());
        assertEquals(1, list.getData().getRows().size());
        assertEquals(1, list.getData().getTotal());
        assertEquals(1L, detail.getData().getSpaceId());
    }

    @Test
    void createUpdateDeleteForwardToService() {
        WikiSpaceCreateDTO create = new WikiSpaceCreateDTO();
        create.setSpaceCode("PRD");
        create.setSpaceName("项目文档");
        when(spaceService.createSpace(create)).thenReturn(7L);

        WikiSpaceUpdateDTO update = new WikiSpaceUpdateDTO();
        update.setSpaceId(7L);
        update.setStatus(1);

        assertEquals(7L, controller.add(create).getData());
        assertEquals(200, controller.edit(update).getCode());
        assertEquals(200, controller.remove(7L).getCode());

        verify(spaceService).updateSpace(update);
        verify(spaceService).deleteSpace(7L);
    }

    @Test
    void writeMethodsCarryExpectedPermissionCodes() throws Exception {
        RequestMapping mapping = WikiSpaceController.class.getAnnotation(RequestMapping.class);
        assertNotNull(mapping);
        assertArrayEquals(new String[]{"/api/wiki/space"}, mapping.value());

        assertPermission("add", new Class<?>[]{WikiSpaceCreateDTO.class}, "wiki:space:add");
        assertPermission("edit", new Class<?>[]{WikiSpaceUpdateDTO.class}, "wiki:space:edit");
        assertPermission("remove", new Class<?>[]{Long.class}, "wiki:space:remove");
    }

    @Test
    void queryMethodsCarryNoPermissionAnnotation() throws Exception {
        assertNull(WikiSpaceController.class
                .getMethod("list", WikiSpaceQueryDTO.class, PageQuery.class)
                .getAnnotation(PreAuthorize.class));
        assertNull(WikiSpaceController.class
                .getMethod("detail", Long.class)
                .getAnnotation(PreAuthorize.class));
    }

    private void assertPermission(String methodName, Class<?>[] parameterTypes, String expected) throws Exception {
        Method method = WikiSpaceController.class.getMethod(methodName, parameterTypes);
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, methodName + " missing @PreAuthorize");
        assertEquals("@permissionChecker.has('" + expected + "')", annotation.value());
    }
}
