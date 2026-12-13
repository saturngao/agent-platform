package com.aip.platform.wiki.controller;

import com.aip.platform.common.BusinessException;
import com.aip.platform.common.R;
import com.aip.platform.wiki.dto.WikiAstBlockItemDTO;
import com.aip.platform.wiki.dto.WikiAstBlockQueryDTO;
import com.aip.platform.wiki.dto.WikiAstImportDTO;
import com.aip.platform.wiki.dto.WikiAstImportResultDTO;
import com.aip.platform.wiki.entity.WikiAstBlock;
import com.aip.platform.wiki.entity.WikiPage;
import com.aip.platform.wiki.entity.WikiSpace;
import com.aip.platform.wiki.mapper.WikiAstBlockMapper;
import com.aip.platform.wiki.mapper.WikiPageMapper;
import com.aip.platform.wiki.mapper.WikiSpaceMapper;
import com.aip.platform.wiki.service.impl.WikiAstImportServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AST 清单导入接口单测：JUnit 5 + Mockito，不启动 Spring 上下文、不连库。
 *
 * <p>控制器直接 {@code new}；服务实现使用真实纯逻辑组件 + Mapper 内存桩，
 * 以便验证“字段缺失 / 命中排除路径时整批拒绝且不写入任何代码块与页面”。</p>
 */
@ExtendWith(MockitoExtension.class)
class WikiAstImportControllerTest {

    @Mock
    private WikiAstBlockMapper astBlockMapper;

    @Mock
    private WikiPageMapper pageMapper;

    @Mock
    private WikiSpaceMapper spaceMapper;

    private final List<WikiAstBlock> blocks = new ArrayList<>();

    private WikiAstImportController controller;

    @BeforeEach
    void setUp() {
        WikiAstImportServiceImpl service = new WikiAstImportServiceImpl(pageMapper, spaceMapper);
        ReflectionTestUtils.setField(service, "baseMapper", astBlockMapper);
        controller = new WikiAstImportController(service);

        blocks.clear();

        lenient().when(spaceMapper.selectList(any())).thenReturn(List.of(codeSpace(10L)));
        lenient().when(pageMapper.selectValidByRepoId(anyString())).thenReturn(List.of());
        lenient().when(astBlockMapper.selectValidByRepoId(anyString())).thenAnswer(i -> List.copyOf(blocks));
        lenient().when(astBlockMapper.insert(any(WikiAstBlock.class))).thenAnswer(invocation -> {
            WikiAstBlock block = invocation.getArgument(0);
            block.setBlockId((long) (blocks.size() + 1));
            blocks.add(block);
            return 1;
        });
        lenient().when(astBlockMapper.updateFieldsById(any(WikiAstBlock.class))).thenAnswer(invocation -> {
            WikiAstBlock incoming = invocation.getArgument(0);
            for (int i = 0; i < blocks.size(); i++) {
                if (incoming.getBlockId().equals(blocks.get(i).getBlockId())) {
                    blocks.set(i, incoming);
                    return 1;
                }
            }
            return 0;
        });
        lenient().when(astBlockMapper.markStaleById(anyLong())).thenAnswer(invocation -> {
            Long blockId = invocation.getArgument(0);
            for (WikiAstBlock block : blocks) {
                if (blockId.equals(block.getBlockId()) && "ACTIVE".equals(block.getStatus())) {
                    block.setStatus("STALE");
                    return 1;
                }
            }
            return 0;
        });
        lenient().when(pageMapper.insert(any(WikiPage.class))).thenAnswer(invocation -> {
            WikiPage page = invocation.getArgument(0);
            page.setPageId(100L + blocks.size());
            return 1;
        });
        lenient().when(pageMapper.updateById(any(WikiPage.class))).thenReturn(1);
    }

    /* ------------------------- 路由与权限 ------------------------- */

    @Test
    void controllerMappingMatchesApiContract() throws Exception {
        RequestMapping mapping = WikiAstImportController.class.getAnnotation(RequestMapping.class);
        assertNotNull(mapping);
        assertArrayEquals(new String[]{"/api/wiki/ast"}, mapping.value());

        Method importMethod = WikiAstImportController.class.getMethod("importManifest", WikiAstImportDTO.class);
        assertArrayEquals(new String[]{"/import"}, importMethod.getAnnotation(PostMapping.class).value());

        Method listMethod = WikiAstImportController.class.getMethod("listBlocks", Long.class, String.class);
        assertArrayEquals(new String[]{"/block/list"}, listMethod.getAnnotation(GetMapping.class).value());
    }

    @Test
    void importCarriesAstGeneratePermissionAndListCarriesNone() throws Exception {
        Method importMethod = WikiAstImportController.class.getMethod("importManifest", WikiAstImportDTO.class);
        PreAuthorize preAuthorize = importMethod.getAnnotation(PreAuthorize.class);
        assertNotNull(preAuthorize, "import 缺少 @PreAuthorize");
        assertEquals("@permissionChecker.has('wiki:ast:generate')", preAuthorize.value());

        assertNull(WikiAstImportController.class
                .getMethod("listBlocks", Long.class, String.class)
                .getAnnotation(PreAuthorize.class));
    }

    /* ------------------------- 整批拒绝 ------------------------- */

    @Test
    void missingRequiredFieldRejectsWholeBatchWithoutWritingAnything() {
        WikiAstImportDTO dto = manifest(List.of(
                item("server/src/Main.java", "Main", 1, 20),
                item("server/src/Other.java", null, 1, 20)));

        BusinessException e = assertThrows(BusinessException.class, () -> controller.importManifest(dto));

        assertTrue(e.getMessage().contains("symbol"), e.getMessage());
        verify(astBlockMapper, never()).insert(any(WikiAstBlock.class));
        verify(astBlockMapper, never()).updateFieldsById(any(WikiAstBlock.class));
        verify(astBlockMapper, never()).markStaleById(anyLong());
        verify(pageMapper, never()).insert(any(WikiPage.class));
        verify(pageMapper, never()).updateById(any(WikiPage.class));
        assertTrue(blocks.isEmpty());
    }

    @Test
    void excludedPathRejectsWholeBatchWithoutWritingAnything() {
        WikiAstImportDTO dto = manifest(List.of(
                item("server/src/Main.java", "Main", 1, 20),
                item("web/node_modules/pkg/index.js", "run", 1, 5)));

        BusinessException e = assertThrows(BusinessException.class, () -> controller.importManifest(dto));

        assertTrue(e.getMessage().contains("node_modules"), e.getMessage());
        verify(astBlockMapper, never()).insert(any(WikiAstBlock.class));
        verify(astBlockMapper, never()).updateFieldsById(any(WikiAstBlock.class));
        verify(astBlockMapper, never()).markStaleById(anyLong());
        verify(pageMapper, never()).insert(any(WikiPage.class));
        assertTrue(blocks.isEmpty());
    }

    /* ------------------------- 正常导入 ------------------------- */

    @Test
    void importCreatesPagesAndUpsertsBlocks() {
        WikiAstImportDTO dto = manifest(List.of(
                item("server/src/Main.java", "Main", 1, 20),
                item("server/src/Main.java", "Main.run", 21, 40),
                item("server/src/Other.java", "Other", 1, 10)));

        R<WikiAstImportResultDTO> response = controller.importManifest(dto);

        assertEquals(200, response.getCode());
        WikiAstImportResultDTO result = response.getData();
        assertEquals("agent-platform", result.getRepoId());
        assertEquals(2, result.getPagesCreated());
        assertEquals(0, result.getPagesUpdated());
        assertEquals(3, result.getBlocksUpserted());
        assertEquals(0, result.getBlocksStaled());
        assertEquals(3, blocks.size());
        assertTrue(blocks.stream().allMatch(b -> "ACTIVE".equals(b.getStatus())));
        assertEquals(List.of(
                        "agent-platform:server/src/Main.java#Main@1-20",
                        "agent-platform:server/src/Main.java#Main.run@21-40",
                        "agent-platform:server/src/Other.java#Other@1-10"),
                blocks.stream().map(WikiAstBlock::getBlockKey).toList());
    }

    @Test
    void blockListForwardsPageIdAndStatus() {
        WikiAstBlock block = new WikiAstBlock();
        block.setBlockId(1L);
        block.setBlockKey("repo:src/Main.java#Main@1-20");
        when(astBlockMapper.selectByPageId(41L, "STALE")).thenReturn(List.of(block));

        R<List<WikiAstBlock>> response = controller.listBlocks(41L, "STALE");

        assertEquals(200, response.getCode());
        assertEquals(1, response.getData().size());
        verify(astBlockMapper).selectByPageId(41L, "STALE");
    }

    @Test
    void blockListRejectsMissingPageId() {
        assertThrows(BusinessException.class, () -> controller.listBlocks(null, null));
        verify(astBlockMapper, never()).selectByPageId(anyLong(), any());
    }

    @Test
    void blockListRejectsIllegalStatus() {
        assertThrows(BusinessException.class, () -> controller.listBlocks(41L, "GONE"));
        verify(astBlockMapper, never()).selectByPageId(anyLong(), any());
    }

    @Test
    void blockQueryDtoCarriesPageIdAndStatus() {
        WikiAstBlockQueryDTO query = new WikiAstBlockQueryDTO();
        query.setPageId(41L);
        query.setStatus("ACTIVE");

        assertEquals(41L, query.getPageId());
        assertEquals("ACTIVE", query.getStatus());
    }

    /* ------------------------- fixtures ------------------------- */

    private static WikiAstImportDTO manifest(List<WikiAstBlockItemDTO> items) {
        WikiAstImportDTO dto = new WikiAstImportDTO();
        dto.setRepoId("agent-platform");
        dto.setCommitId("abc123");
        dto.setBlocks(items);
        return dto;
    }

    private static WikiAstBlockItemDTO item(String relPath, String symbol, Integer startLine, Integer endLine) {
        WikiAstBlockItemDTO item = new WikiAstBlockItemDTO();
        item.setRelPath(relPath);
        item.setLang("java");
        item.setModule("server");
        item.setSymbol(symbol);
        item.setSymbolKind("class");
        item.setStartLine(startLine);
        item.setEndLine(endLine);
        item.setContent("class X {}");
        return item;
    }

    private static WikiSpace codeSpace(Long spaceId) {
        WikiSpace space = new WikiSpace();
        space.setSpaceId(spaceId);
        space.setSpaceCode("code");
        space.setSpaceName("代码空间");
        space.setSpaceType("CODE");
        space.setStatus(0);
        space.setDelFlag(0);
        return space;
    }
}
