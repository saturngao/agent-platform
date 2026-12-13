package com.aip.platform.wiki.support;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.dto.WikiAstBlockItemDTO;
import com.aip.platform.wiki.entity.WikiAstBlock;
import com.aip.platform.wiki.entity.WikiPage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AST 导入计划纯逻辑单测（不启动 Spring、不连库）。
 *
 * <p>覆盖：按 relPath 聚合生成 / 更新页面、重复导入同一清单只更新不新增、
 * 未出现的既有块标记失效且不物理删除。</p>
 */
class AstImportPlanTest {

    private final AstImportPlan planner = new AstImportPlan();

    /* ------------------------- 按 relPath 聚合 ------------------------- */

    @Test
    void aggregatesBlocksIntoOnePagePerRelPath() {
        List<WikiAstBlockItemDTO> items = List.of(
                item("server/src/Main.java", "Main", "class", 1, 20),
                item("server/src/Main.java", "Main.run", "method", 21, 40),
                item("server/src/Other.java", "Other", "class", 1, 10));

        AstImportPlan.Result plan = planner.plan("repo", items, List.of(), List.of());

        assertEquals(2, plan.getPages().size());
        assertEquals(List.of("server/src/Main.java", "server/src/Other.java"),
                plan.getPages().stream().map(AstImportPlan.PagePlan::getRelPath).toList());
        assertEquals(2, plan.getPages().get(0).getItems().size());
        assertEquals(1, plan.getPages().get(1).getItems().size());
        assertEquals(3, plan.getBlocks().size());
    }

    @Test
    void generatesOneUpsertPerBlockWithStableBlockKey() {
        List<WikiAstBlockItemDTO> items = List.of(
                item("server/src/Main.java", "Main", "class", 1, 20),
                item("server/src/Main.java", "Main.run", "method", 21, 40));

        AstImportPlan.Result plan = planner.plan("repo", items, List.of(), List.of());

        assertEquals(List.of("repo:server/src/Main.java#Main@1-20",
                        "repo:server/src/Main.java#Main.run@21-40"),
                plan.getBlocks().stream().map(AstImportPlan.BlockPlan::getBlockKey).toList());
        assertTrue(plan.getBlocks().stream().allMatch(b -> b.getExistingBlockId() == null));
    }

    @Test
    void pageTitleIsRelPathAndContentListsSymbolKindAndLineRange() {
        List<WikiAstBlockItemDTO> items = List.of(
                item("server/src/Main.java", "Main.run", "method", 21, 40));

        AstImportPlan.Result plan = planner.plan("repo", items, List.of(), List.of());
        AstImportPlan.PagePlan page = plan.getPages().get(0);

        assertEquals("server/src/Main.java", page.getTitle());
        assertTrue(page.getContent().contains("Main.run"), page.getContent());
        assertTrue(page.getContent().contains("method"), page.getContent());
        assertTrue(page.getContent().contains("21-40"), page.getContent());
    }

    @Test
    void assignsStableIncreasingSortOrderByLexicographicRelPath() {
        List<WikiAstBlockItemDTO> items = List.of(
                item("server/src/c.java", "C", "class", 1, 10),
                item("server/src/a.java", "A", "class", 1, 10),
                item("server/src/b.java", "B", "class", 1, 10));

        AstImportPlan.Result plan = planner.plan("repo", items, List.of(), List.of());

        assertEquals(List.of("server/src/a.java", "server/src/b.java", "server/src/c.java"),
                plan.getPages().stream().map(AstImportPlan.PagePlan::getRelPath).toList());
        assertEquals(List.of(0, 1, 2),
                plan.getPages().stream().map(AstImportPlan.PagePlan::getSortOrder).toList());
    }

    @Test
    void sortOrderAccountsForExistingRepoPagesNotInManifest() {
        List<WikiPage> existingPages = List.of(page(9L, "repo", "server/src/b.java"));

        AstImportPlan.Result plan = planner.plan("repo",
                List.of(item("server/src/a.java", "A", "class", 1, 10),
                        item("server/src/c.java", "C", "class", 1, 10)),
                existingPages, List.of());

        assertEquals(List.of(0, 2),
                plan.getPages().stream().map(AstImportPlan.PagePlan::getSortOrder).toList());
    }

    /* ------------------------- 幂等 ------------------------- */

    @Test
    void reimportingSameManifestOnlyUpdatesExistingRecords() {
        List<WikiAstBlockItemDTO> items = List.of(
                item("server/src/Main.java", "Main", "class", 1, 20));

        List<WikiPage> existingPages = List.of(page(5L, "repo", "server/src/Main.java"));
        List<WikiAstBlock> existingBlocks = List.of(block(11L, "repo",
                "repo:server/src/Main.java#Main@1-20", 5L, "server/src/Main.java", "ACTIVE"));

        AstImportPlan.Result plan = planner.plan("repo", items, existingPages, existingBlocks);

        assertEquals(0, plan.getPagesToCreate().size());
        assertEquals(1, plan.getPagesToUpdate().size());
        assertEquals(5L, plan.getPages().get(0).getExistingPageId());
        assertEquals(11L, plan.getBlocks().get(0).getExistingBlockId());
        assertTrue(plan.getStaleBlockIds().isEmpty());
    }

    @Test
    void reappearingBlockIsPlannedForUpdateBackToActive() {
        List<WikiAstBlockItemDTO> items = List.of(
                item("server/src/Main.java", "Main", "class", 1, 20));
        List<WikiAstBlock> existingBlocks = List.of(block(11L, "repo",
                "repo:server/src/Main.java#Main@1-20", 5L, "server/src/Main.java", "STALE"));

        AstImportPlan.Result plan = planner.plan("repo", items, List.of(page(5L, "repo", "server/src/Main.java")),
                existingBlocks);

        assertEquals(11L, plan.getBlocks().get(0).getExistingBlockId());
        assertTrue(plan.getStaleBlockIds().isEmpty(), "重新出现的块不应被标记失效");
    }

    /* ------------------------- 失效标记 ------------------------- */

    @Test
    void marksExistingActiveBlocksMissingFromManifestAsStale() {
        List<WikiAstBlockItemDTO> items = List.of(
                item("server/src/Main.java", "Main", "class", 1, 20));
        List<WikiAstBlock> existingBlocks = List.of(
                block(11L, "repo", "repo:server/src/Main.java#Main@1-20", 5L, "server/src/Main.java", "ACTIVE"),
                block(12L, "repo", "repo:server/src/Main.java#Main.run@21-40", 5L, "server/src/Main.java", "ACTIVE"));

        AstImportPlan.Result plan = planner.plan("repo", items,
                List.of(page(5L, "repo", "server/src/Main.java")), existingBlocks);

        assertEquals(List.of(12L), plan.getStaleBlockIds());
        // 失效只标记状态，计划中不产生任何删除动作；既有块记录仍可被查询
        assertEquals(2, existingBlocks.size());
        assertEquals("ACTIVE", existingBlocks.get(1).getStatus());
    }

    @Test
    void alreadyStaleBlocksAreNotMarkedAgain() {
        List<WikiAstBlockItemDTO> items = List.of(
                item("server/src/Main.java", "Main", "class", 1, 20));
        List<WikiAstBlock> existingBlocks = List.of(
                block(11L, "repo", "repo:server/src/Main.java#Main@1-20", 5L, "server/src/Main.java", "ACTIVE"),
                block(12L, "repo", "repo:server/src/Main.java#Gone@21-40", 5L, "server/src/Main.java", "STALE"));

        AstImportPlan.Result plan = planner.plan("repo", items,
                List.of(page(5L, "repo", "server/src/Main.java")), existingBlocks);

        assertTrue(plan.getStaleBlockIds().isEmpty());
    }

    @Test
    void staleMarkingIsScopedToSameRepo() {
        List<WikiAstBlockItemDTO> items = List.of(
                item("server/src/Main.java", "Main", "class", 1, 20));
        List<WikiAstBlock> existingBlocks = List.of(
                block(11L, "repo", "repo:server/src/Main.java#Main@1-20", 5L, "server/src/Main.java", "ACTIVE"),
                block(21L, "other-repo", "other-repo:src/X.java#X@1-9", 6L, "src/X.java", "ACTIVE"));

        AstImportPlan.Result plan = planner.plan("repo", items,
                List.of(page(5L, "repo", "server/src/Main.java")), existingBlocks);

        assertTrue(plan.getStaleBlockIds().isEmpty(), "其他仓库的块不应被标记失效");
    }

    @Test
    void logicallyDeletedBlocksAreNeitherUpsertedNorStaled() {
        List<WikiAstBlockItemDTO> items = List.of(
                item("server/src/Main.java", "Main", "class", 1, 20));
        WikiAstBlock deleted = block(11L, "repo",
                "repo:server/src/Main.java#Main@1-20", 5L, "server/src/Main.java", "ACTIVE");
        deleted.setDelFlag(2);

        AstImportPlan.Result plan = planner.plan("repo", items,
                List.of(page(5L, "repo", "server/src/Main.java")), List.of(deleted));

        assertNull(plan.getBlocks().get(0).getExistingBlockId());
        assertTrue(plan.getStaleBlockIds().isEmpty());
    }

    /* ------------------------- 页面查找 ------------------------- */

    @Test
    void pagesOfOtherReposAreNotReused() {
        List<WikiPage> existingPages = List.of(page(7L, "other-repo", "server/src/Main.java"));

        AstImportPlan.Result plan = planner.plan("repo",
                List.of(item("server/src/Main.java", "Main", "class", 1, 20)),
                existingPages, List.of());

        assertEquals(1, plan.getPagesToCreate().size());
        assertNull(plan.getPages().get(0).getExistingPageId());
    }

    @Test
    void logicallyDeletedPagesAreNotReused() {
        WikiPage deleted = page(7L, "repo", "server/src/Main.java");
        deleted.setDelFlag(2);

        AstImportPlan.Result plan = planner.plan("repo",
                List.of(item("server/src/Main.java", "Main", "class", 1, 20)),
                List.of(deleted), List.of());

        assertEquals(1, plan.getPagesToCreate().size());
    }

    /* ------------------------- 整批拒绝 ------------------------- */

    @Test
    void rejectsDuplicateBlockKeyWithinManifest() {
        List<WikiAstBlockItemDTO> items = List.of(
                item("server/src/Main.java", "Main", "class", 1, 20),
                item("server/src/Main.java", "Main", "class", 1, 20));

        BusinessException e = assertThrows(BusinessException.class,
                () -> planner.plan("repo", items, List.of(), List.of()));

        assertTrue(e.getMessage().contains("重复"), e.getMessage());
    }

    @Test
    void rejectsEmptyManifest() {
        assertThrows(BusinessException.class, () -> planner.plan("repo", List.of(), List.of(), List.of()));
        assertThrows(BusinessException.class, () -> planner.plan("repo", null, List.of(), List.of()));
    }

    @Test
    void rejectsMissingRepoId() {
        assertThrows(BusinessException.class,
                () -> planner.plan("  ", List.of(item("server/src/Main.java", "Main", "class", 1, 20)),
                        List.of(), List.of()));
    }

    @Test
    void planDoesNotMutateInputCollections() {
        WikiAstBlockItemDTO item = item("./server/src/Main.java", "  Main  ", "class", 1, 20);
        List<WikiAstBlockItemDTO> items = List.of(item);

        planner.plan("repo", items, List.of(), List.of());

        assertEquals("./server/src/Main.java", item.getRelPath());
        assertEquals("  Main  ", item.getSymbol());
        assertFalse(items.isEmpty());
    }

    /* ------------------------- fixtures ------------------------- */

    private static WikiAstBlockItemDTO item(String relPath, String symbol, String symbolKind,
                                            Integer startLine, Integer endLine) {
        WikiAstBlockItemDTO item = new WikiAstBlockItemDTO();
        item.setRelPath(relPath);
        item.setLang("java");
        item.setModule("server");
        item.setSymbol(symbol);
        item.setSymbolKind(symbolKind);
        item.setStartLine(startLine);
        item.setEndLine(endLine);
        item.setContent("class " + symbol + " {}");
        return item;
    }

    private static WikiPage page(Long pageId, String repoId, String relPath) {
        WikiPage page = new WikiPage();
        page.setPageId(pageId);
        page.setSpaceId(10L);
        page.setParentId(0L);
        page.setTitle(relPath);
        page.setDocType("CODE");
        page.setSourceType("AST");
        page.setRepoId(repoId);
        page.setRelPath(relPath);
        page.setSortOrder(0);
        page.setDelFlag(0);
        return page;
    }

    private static WikiAstBlock block(Long blockId, String repoId, String blockKey, Long pageId,
                                       String relPath, String status) {
        WikiAstBlock block = new WikiAstBlock();
        block.setBlockId(blockId);
        block.setBlockKey(blockKey);
        block.setPageId(pageId);
        block.setRepoId(repoId);
        block.setRelPath(relPath);
        block.setStatus(status);
        block.setDelFlag(0);
        return block;
    }
}
