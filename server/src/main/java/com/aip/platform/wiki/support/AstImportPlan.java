package com.aip.platform.wiki.support;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.dto.WikiAstBlockItemDTO;
import com.aip.platform.wiki.entity.WikiAstBlock;
import com.aip.platform.wiki.entity.WikiPage;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * AST 导入计划纯逻辑组件
 *
 * <p>可直接 {@code new}，不依赖 Spring、数据库或 Mapper：给定规范化清单与既有页面 / 代码块状态，
 * 计算本次导入要新建或更新的页面、要 upsert 的代码块、要标记失效的代码块，供服务层在单事务内执行。
 * 组件本身不修改任何入参对象，也不产生任何写入副作用。</p>
 */
public class AstImportPlan {

    private final AstManifestValidator validator;

    private final AstBlockKey blockKey;

    public AstImportPlan() {
        this(new AstManifestValidator());
    }

    public AstImportPlan(AstManifestValidator validator) {
        this.validator = validator == null ? new AstManifestValidator() : validator;
        this.blockKey = new AstBlockKey();
    }

    /**
     * 计算导入计划。
     *
     * @param repoId         仓库标识
     * @param items          清单项（原始入参即可，组件内部校验并规范化，不修改入参）
     * @param existingPages  该仓库的既有有效页面（可为空）
     * @param existingBlocks 该仓库的既有有效代码块（可为空）
     * @return 导入计划
     */
    public Result plan(String repoId, List<WikiAstBlockItemDTO> items,
                       List<WikiPage> existingPages, List<WikiAstBlock> existingBlocks) {
        String repo = repoId == null ? "" : repoId.trim();
        if (repo.isEmpty()) {
            throw new BusinessException("仓库标识不能为空");
        }
        List<WikiAstBlockItemDTO> normalized = validator.validate(repo, items);

        Map<String, WikiPage> pageByRelPath = indexValidPages(repo, existingPages);
        Map<String, WikiAstBlock> blockByKey = indexValidBlocks(repo, existingBlocks);

        // 同一清单内块标识必须互不相同，否则唯一索引无法保证幂等
        Set<String> manifestKeys = new HashSet<>();
        List<BlockPlan> blockPlans = new ArrayList<>(normalized.size());
        for (WikiAstBlockItemDTO item : normalized) {
            String key = validator.blockKeyOf(repo, item);
            if (!manifestKeys.add(key)) {
                throw new BusinessException("清单中存在重复的块标识：" + key);
            }
            WikiAstBlock existing = blockByKey.get(key);
            blockPlans.add(new BlockPlan(key, item, existing == null ? null : existing.getBlockId()));
        }

        // 按 relPath 聚合，字典序赋稳定递增 sortOrder（与该仓库既有页面共同排序）
        Map<String, List<WikiAstBlockItemDTO>> itemsByRelPath = new LinkedHashMap<>();
        for (WikiAstBlockItemDTO item : normalized) {
            itemsByRelPath.computeIfAbsent(item.getRelPath(), k -> new ArrayList<>()).add(item);
        }
        Set<String> orderedRelPaths = new TreeSet<>(pageByRelPath.keySet());
        orderedRelPaths.addAll(itemsByRelPath.keySet());
        Map<String, Integer> sortOrderByRelPath = new HashMap<>();
        int index = 0;
        for (String relPath : orderedRelPaths) {
            sortOrderByRelPath.put(relPath, index++);
        }

        List<PagePlan> pagePlans = new ArrayList<>(itemsByRelPath.size());
        for (Map.Entry<String, List<WikiAstBlockItemDTO>> entry : itemsByRelPath.entrySet()) {
            String relPath = entry.getKey();
            List<WikiAstBlockItemDTO> pageItems = entry.getValue();
            pageItems.sort(Comparator
                    .comparing(WikiAstBlockItemDTO::getStartLine)
                    .thenComparing(WikiAstBlockItemDTO::getEndLine)
                    .thenComparing(item -> blockKey.symbolOrPlaceholder(item.getSymbol())));
            WikiPage existing = pageByRelPath.get(relPath);
            pagePlans.add(new PagePlan(relPath, renderContent(relPath, pageItems),
                    sortOrderByRelPath.get(relPath),
                    existing == null ? null : existing.getPageId(), pageItems));
        }
        pagePlans.sort(Comparator.comparing(PagePlan::getRelPath));

        // 未出现在本次清单中的既有 ACTIVE 块标记失效（不物理删除）
        List<Long> staleBlockIds = new ArrayList<>();
        for (WikiAstBlock existing : blockByKey.values()) {
            if (manifestKeys.contains(existing.getBlockKey())) {
                continue;
            }
            if (WikiConstants.AST_STATUS_ACTIVE.equalsIgnoreCase(existing.getStatus())) {
                staleBlockIds.add(existing.getBlockId());
            }
        }
        staleBlockIds.sort(Comparator.naturalOrder());

        return new Result(repo, pagePlans, blockPlans, staleBlockIds);
    }

    /**
     * 生成代码文档页面的 Markdown 概要正文。
     */
    public String renderContent(String relPath, List<WikiAstBlockItemDTO> items) {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(relPath).append("\n\n");
        sb.append("> 本页面由 AST 清单导入生成，不支持人工编辑。\n\n");
        sb.append("| 符号 | 符号类型 | 行区间 |\n");
        sb.append("| --- | --- | --- |\n");
        for (WikiAstBlockItemDTO item : items) {
            sb.append("| ").append(blockKey.symbolOrPlaceholder(item.getSymbol()))
                    .append(" | ").append(nullToDash(item.getSymbolKind()))
                    .append(" | ").append(item.getStartLine()).append("-").append(item.getEndLine())
                    .append(" |\n");
        }
        return sb.toString();
    }

    private Map<String, WikiPage> indexValidPages(String repoId, List<WikiPage> existingPages) {
        Map<String, WikiPage> byRelPath = new LinkedHashMap<>();
        if (existingPages == null) {
            return byRelPath;
        }
        for (WikiPage page : existingPages) {
            if (page == null || page.getRelPath() == null || isDeleted(page.getDelFlag())) {
                continue;
            }
            if (!repoId.equals(page.getRepoId())) {
                continue;
            }
            byRelPath.putIfAbsent(page.getRelPath(), page);
        }
        return byRelPath;
    }

    private Map<String, WikiAstBlock> indexValidBlocks(String repoId, List<WikiAstBlock> existingBlocks) {
        Map<String, WikiAstBlock> byKey = new LinkedHashMap<>();
        if (existingBlocks == null) {
            return byKey;
        }
        for (WikiAstBlock block : existingBlocks) {
            if (block == null || block.getBlockKey() == null || isDeleted(block.getDelFlag())) {
                continue;
            }
            if (!repoId.equals(block.getRepoId())) {
                continue;
            }
            byKey.putIfAbsent(block.getBlockKey(), block);
        }
        return byKey;
    }

    private boolean isDeleted(Integer delFlag) {
        return delFlag != null && delFlag == WikiConstants.DELETED;
    }

    private String nullToDash(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    /* ------------------------- 计划结果 ------------------------- */

    /**
     * 导入计划结果：页面计划、块 upsert 计划与失效块标识。
     */
    public static final class Result {

        private final String repoId;

        private final List<PagePlan> pages;

        private final List<BlockPlan> blocks;

        private final List<Long> staleBlockIds;

        Result(String repoId, List<PagePlan> pages, List<BlockPlan> blocks, List<Long> staleBlockIds) {
            this.repoId = repoId;
            this.pages = List.copyOf(pages);
            this.blocks = List.copyOf(blocks);
            this.staleBlockIds = List.copyOf(staleBlockIds);
        }

        public String getRepoId() {
            return repoId;
        }

        /** 全部页面计划（按 relPath 字典序） */
        public List<PagePlan> getPages() {
            return pages;
        }

        /** 需要新建的页面计划 */
        public List<PagePlan> getPagesToCreate() {
            return pages.stream().filter(page -> page.getExistingPageId() == null).toList();
        }

        /** 需要更新的页面计划 */
        public List<PagePlan> getPagesToUpdate() {
            return pages.stream().filter(page -> page.getExistingPageId() != null).toList();
        }

        /** 全部代码块 upsert 计划 */
        public List<BlockPlan> getBlocks() {
            return blocks;
        }

        /** 需要标记为 STALE 的既有代码块标识（不物理删除） */
        public List<Long> getStaleBlockIds() {
            return staleBlockIds;
        }
    }

    /**
     * 单个页面的导入计划。
     */
    public static final class PagePlan {

        private final String relPath;

        private final String content;

        private final Integer sortOrder;

        private final Long existingPageId;

        private final List<WikiAstBlockItemDTO> items;

        PagePlan(String relPath, String content, Integer sortOrder, Long existingPageId,
                 List<WikiAstBlockItemDTO> items) {
            this.relPath = relPath;
            this.content = content;
            this.sortOrder = sortOrder;
            this.existingPageId = existingPageId;
            this.items = List.copyOf(items);
        }

        public String getRelPath() {
            return relPath;
        }

        /** 页面标题固定取 relPath */
        public String getTitle() {
            return relPath;
        }

        /** 页面正文（Markdown 概要） */
        public String getContent() {
            return content;
        }

        /** 稳定递增的同级排序值 */
        public Integer getSortOrder() {
            return sortOrder;
        }

        /** 既有页面ID；为 null 表示需要新建 */
        public Long getExistingPageId() {
            return existingPageId;
        }

        /** 聚合到该页面的清单项（按行号升序） */
        public List<WikiAstBlockItemDTO> getItems() {
            return items;
        }
    }

    /**
     * 单个代码块的 upsert 计划。
     */
    public static final class BlockPlan {

        private final String blockKey;

        private final WikiAstBlockItemDTO item;

        private final Long existingBlockId;

        BlockPlan(String blockKey, WikiAstBlockItemDTO item, Long existingBlockId) {
            this.blockKey = blockKey;
            this.item = item;
            this.existingBlockId = existingBlockId;
        }

        public String getBlockKey() {
            return blockKey;
        }

        public WikiAstBlockItemDTO getItem() {
            return item;
        }

        public String getRelPath() {
            return item.getRelPath();
        }

        /** 既有代码块ID；为 null 表示需要新建 */
        public Long getExistingBlockId() {
            return existingBlockId;
        }
    }
}
