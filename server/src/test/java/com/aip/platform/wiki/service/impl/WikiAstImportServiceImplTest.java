package com.aip.platform.wiki.service.impl;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.dto.WikiAstBlockItemDTO;
import com.aip.platform.wiki.dto.WikiAstImportDTO;
import com.aip.platform.wiki.dto.WikiAstImportResultDTO;
import com.aip.platform.wiki.entity.WikiAstBlock;
import com.aip.platform.wiki.entity.WikiPage;
import com.aip.platform.wiki.entity.WikiSpace;
import com.aip.platform.wiki.mapper.WikiAstBlockMapper;
import com.aip.platform.wiki.mapper.WikiPageMapper;
import com.aip.platform.wiki.mapper.WikiSpaceMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * AST 清单导入服务单测：不启动 Spring、不连库，Mapper 用内存状态桩。
 *
 * <p>覆盖：单事务内的页面聚合写入、重复导入幂等（只更新不新增）、
 * 未出现的既有块标记失效且记录仍可查询、整批拒绝不写入任何数据。</p>
 */
@ExtendWith(MockitoExtension.class)
class WikiAstImportServiceImplTest {

    @Mock
    private WikiAstBlockMapper astBlockMapper;

    @Mock
    private WikiPageMapper pageMapper;

    @Mock
    private WikiSpaceMapper spaceMapper;

    private final List<WikiAstBlock> blocks = new ArrayList<>();

    private final List<WikiPage> pages = new ArrayList<>();

    private WikiAstImportServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new WikiAstImportServiceImpl(pageMapper, spaceMapper);
        ReflectionTestUtils.setField(service, "baseMapper", astBlockMapper);

        blocks.clear();
        pages.clear();

        lenient().when(spaceMapper.selectList(any())).thenReturn(List.of(codeSpace(10L)));
        lenient().when(pageMapper.selectValidByRepoId(anyString())).thenAnswer(i -> List.copyOf(pages));
        lenient().when(astBlockMapper.selectValidByRepoId(anyString())).thenAnswer(i -> List.copyOf(blocks));

        lenient().when(pageMapper.insert(any(WikiPage.class))).thenAnswer(invocation -> {
            WikiPage page = invocation.getArgument(0);
            page.setPageId(100L + pages.size());
            pages.add(page);
            return 1;
        });
        lenient().when(pageMapper.updateById(any(WikiPage.class))).thenAnswer(invocation -> {
            WikiPage incoming = invocation.getArgument(0);
            for (int i = 0; i < pages.size(); i++) {
                if (incoming.getPageId().equals(pages.get(i).getPageId())) {
                    pages.set(i, incoming);
                    return 1;
                }
            }
            return 0;
        });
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
    }

    /* ------------------------- 首次导入 ------------------------- */

    @Test
    void firstImportCreatesPagesAndBlocks() {
        WikiAstImportResultDTO result = service.importManifest(manifest(List.of(
                item("server/src/Main.java", "Main", 1, 20),
                item("server/src/Main.java", "Main.run", 21, 40),
                item("server/src/Other.java", "Other", 1, 10))));

        assertEquals("agent-platform", result.getRepoId());
        assertEquals(2, result.getPagesCreated());
        assertEquals(0, result.getPagesUpdated());
        assertEquals(3, result.getBlocksUpserted());
        assertEquals(0, result.getBlocksStaled());
        assertEquals(2, pages.size());
        assertEquals(3, blocks.size());
        assertTrue(pages.stream().allMatch(p -> "AST".equals(p.getSourceType())));
        assertTrue(pages.stream().allMatch(p -> "CODE".equals(p.getDocType())));
        assertTrue(pages.stream().allMatch(p -> "agent-platform".equals(p.getRepoId())));
        assertTrue(blocks.stream().allMatch(b -> "ACTIVE".equals(b.getStatus())));
    }

    /* ------------------------- 幂等 ------------------------- */

    @Test
    void reimportingSameManifestUpdatesWithoutCreatingDuplicates() {
        List<WikiAstBlockItemDTO> items = List.of(
                item("server/src/Main.java", "Main", 1, 20),
                item("server/src/Main.java", "Main.run", 21, 40));

        service.importManifest(manifest(items));
        int blockCountAfterFirst = blocks.size();
        int pageCountAfterFirst = pages.size();
        // 只统计第二次导入的调用
        clearInvocations(astBlockMapper, pageMapper);

        WikiAstImportResultDTO second = service.importManifest(manifest(items));

        assertEquals(0, second.getPagesCreated());
        assertEquals(1, second.getPagesUpdated());
        assertEquals(2, second.getBlocksUpserted());
        assertEquals(0, second.getBlocksStaled());
        assertEquals(blockCountAfterFirst, blocks.size(), "重复导入不得产生重复代码块记录");
        assertEquals(pageCountAfterFirst, pages.size(), "重复导入不得产生重复页面");
        verify(astBlockMapper, never()).insert(any(WikiAstBlock.class));
        verify(pageMapper, never()).insert(any(WikiPage.class));
    }

    @Test
    void reimportClearsOptionalFieldsThatBecameNull() {
        WikiAstBlockItemDTO withSignature = item("server/src/Main.java", "Main", 1, 20);
        withSignature.setClassSignature("public class Main");
        service.importManifest(manifest(List.of(withSignature)));

        WikiAstBlockItemDTO withoutSignature = item("server/src/Main.java", "Main", 1, 20);
        service.importManifest(manifest(List.of(withoutSignature)));

        assertEquals(1, blocks.size());
        assertEquals(null, blocks.get(0).getClassSignature());
    }

    /* ------------------------- 失效标记 ------------------------- */

    @Test
    void blocksMissingFromNewManifestAreMarkedStaleAndStillQueryable() {
        service.importManifest(manifest(List.of(
                item("server/src/Main.java", "Main", 1, 20),
                item("server/src/Main.java", "Main.run", 21, 40))));

        WikiAstImportResultDTO second = service.importManifest(manifest(List.of(
                item("server/src/Main.java", "Main", 1, 20))));

        assertEquals(1, second.getBlocksStaled());
        assertEquals(2, blocks.size(), "失效块不得被物理删除");
        assertEquals(1, blocks.stream().filter(b -> "STALE".equals(b.getStatus())).count());
        assertEquals(1, blocks.stream().filter(b -> "ACTIVE".equals(b.getStatus())).count());
    }

    @Test
    void reappearingBlockGoesBackToActive() {
        service.importManifest(manifest(List.of(
                item("server/src/Main.java", "Main", 1, 20),
                item("server/src/Main.java", "Main.run", 21, 40))));
        service.importManifest(manifest(List.of(item("server/src/Main.java", "Main", 1, 20))));

        WikiAstImportResultDTO third = service.importManifest(manifest(List.of(
                item("server/src/Main.java", "Main", 1, 20),
                item("server/src/Main.java", "Main.run", 21, 40))));

        assertEquals(0, third.getBlocksStaled());
        assertTrue(blocks.stream().allMatch(b -> "ACTIVE".equals(b.getStatus())));
    }

    /* ------------------------- 整批拒绝 ------------------------- */

    @Test
    void missingFieldRejectsWholeBatchWithoutWriting() {
        BusinessException e = assertThrows(BusinessException.class, () -> service.importManifest(
                manifest(List.of(item("server/src/Main.java", "Main", 1, 20),
                        item("server/src/Other.java", null, 1, 20)))));

        assertTrue(e.getMessage().contains("symbol"), e.getMessage());
        verify(astBlockMapper, never()).insert(any(WikiAstBlock.class));
        verify(pageMapper, never()).insert(any(WikiPage.class));
        assertTrue(blocks.isEmpty());
        assertTrue(pages.isEmpty());
    }

    @Test
    void excludedPathRejectsWholeBatchWithoutWriting() {
        BusinessException e = assertThrows(BusinessException.class, () -> service.importManifest(
                manifest(List.of(item("server/src/Main.java", "Main", 1, 20),
                        item("server/target/classes/Main.class", "Main", 1, 20)))));

        assertTrue(e.getMessage().contains("target"), e.getMessage());
        verify(astBlockMapper, never()).insert(any(WikiAstBlock.class));
        verify(pageMapper, never()).insert(any(WikiPage.class));
        assertTrue(blocks.isEmpty());
    }

    @Test
    void rejectsMissingRepoIdAndEmptyManifest() {
        WikiAstImportDTO noRepo = manifest(List.of(item("server/src/Main.java", "Main", 1, 20)));
        noRepo.setRepoId(null);
        assertThrows(BusinessException.class, () -> service.importManifest(noRepo));

        WikiAstImportDTO empty = manifest(List.of());
        assertThrows(BusinessException.class, () -> service.importManifest(empty));

        assertThrows(BusinessException.class, () -> service.importManifest(null));
    }

    /* ------------------------- 空间解析 ------------------------- */

    @Test
    void rejectsWhenNoCodeSpaceExists() {
        lenient().when(spaceMapper.selectList(any())).thenReturn(List.of());

        BusinessException e = assertThrows(BusinessException.class, () -> service.importManifest(
                manifest(List.of(item("server/src/Main.java", "Main", 1, 20)))));

        assertTrue(e.getMessage().contains("请先创建代码空间"), e.getMessage());
    }

    @Test
    void rejectsWhenMultipleCodeSpacesExist() {
        lenient().when(spaceMapper.selectList(any()))
                .thenReturn(List.of(codeSpace(10L), codeSpace(11L)));

        BusinessException e = assertThrows(BusinessException.class, () -> service.importManifest(
                manifest(List.of(item("server/src/Main.java", "Main", 1, 20)))));

        assertTrue(e.getMessage().contains("spaceId"), e.getMessage());
    }

    @Test
    void explicitSpaceIdMustExistAndBeUsable() {
        WikiAstImportDTO dto = manifest(List.of(item("server/src/Main.java", "Main", 1, 20)));
        dto.setSpaceId(99L);
        lenient().when(spaceMapper.selectById(99L)).thenReturn(null);

        BusinessException e = assertThrows(BusinessException.class, () -> service.importManifest(dto));

        assertTrue(e.getMessage().contains("空间不可用"), e.getMessage());
    }

    @Test
    void explicitSpaceIdIsUsedWhenValid() {
        WikiAstImportDTO dto = manifest(List.of(item("server/src/Main.java", "Main", 1, 20)));
        dto.setSpaceId(20L);
        lenient().when(spaceMapper.selectById(20L)).thenReturn(codeSpace(20L));

        service.importManifest(dto);

        assertEquals(1, pages.size());
        assertEquals(20L, pages.get(0).getSpaceId());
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
        space.setSpaceCode("code-" + spaceId);
        space.setSpaceName("代码空间");
        space.setSpaceType("CODE");
        space.setStatus(0);
        space.setDelFlag(0);
        return space;
    }
}
