package com.aip.platform.wiki.service.impl;

import com.aip.platform.common.BusinessException;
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
import com.aip.platform.wiki.service.IWikiAstImportService;
import com.aip.platform.wiki.support.AstImportPlan;
import com.aip.platform.wiki.support.PageTreeValidator;
import com.aip.platform.wiki.support.WikiConstants;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * AST 清单导入服务实现
 *
 * <p>校验、块标识归一、页面聚合与失效判定全部委托给纯逻辑组件
 * （{@link AstImportPlan} / {@code AstManifestValidator} / {@code AstBlockKey}）；
 * 计划计算完成前不产生任何写入，因此字段缺失或命中排除路径时整批拒绝且不留下半成品。</p>
 *
 * <p>页面写入直接走 {@link WikiPageMapper}，不经过 {@code WikiPageServiceImpl} 的
 * AST 页面只读守卫——该守卫只拦截人工编辑，导入是 AST 页面的唯一合法写入来源。</p>
 */
@Service
public class WikiAstImportServiceImpl extends ServiceImpl<WikiAstBlockMapper, WikiAstBlock>
        implements IWikiAstImportService {

    private final WikiPageMapper pageMapper;

    private final WikiSpaceMapper spaceMapper;

    private final AstImportPlan importPlan;

    private final PageTreeValidator pageTreeValidator;

    @Autowired
    public WikiAstImportServiceImpl(WikiPageMapper pageMapper, WikiSpaceMapper spaceMapper) {
        this(pageMapper, spaceMapper, new AstImportPlan(), new PageTreeValidator());
    }

    public WikiAstImportServiceImpl(WikiPageMapper pageMapper, WikiSpaceMapper spaceMapper,
                                    AstImportPlan importPlan, PageTreeValidator pageTreeValidator) {
        this.pageMapper = pageMapper;
        this.spaceMapper = spaceMapper;
        this.importPlan = importPlan == null ? new AstImportPlan() : importPlan;
        this.pageTreeValidator = pageTreeValidator == null ? new PageTreeValidator() : pageTreeValidator;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WikiAstImportResultDTO importManifest(WikiAstImportDTO dto) {
        if (dto == null) {
            throw new BusinessException("清单参数不能为空");
        }
        String repoId = dto.getRepoId() == null ? "" : dto.getRepoId().trim();
        if (repoId.isEmpty()) {
            throw new BusinessException("仓库标识不能为空");
        }

        WikiSpace space = resolveSpace(dto.getSpaceId());

        List<WikiPage> existingPages = pageMapper.selectValidByRepoId(repoId);
        List<WikiAstBlock> existingBlocks = baseMapper.selectValidByRepoId(repoId);

        // 计划计算内部完成字段完整性、路径规范化、排除路径与块标识长度校验；
        // 任何校验失败都在此抛出，此时尚未发生任何写入。
        AstImportPlan.Result plan = importPlan.plan(repoId, dto.getBlocks(), existingPages, existingBlocks);

        Map<String, Long> pageIdByRelPath = new HashMap<>();
        int pagesCreated = 0;
        int pagesUpdated = 0;
        for (AstImportPlan.PagePlan pagePlan : plan.getPages()) {
            if (pagePlan.getExistingPageId() == null) {
                WikiPage page = new WikiPage();
                page.setSpaceId(space.getSpaceId());
                page.setParentId(WikiConstants.ROOT_PARENT_ID);
                page.setTitle(pagePlan.getTitle());
                page.setDocType(WikiConstants.DOC_TYPE_CODE);
                page.setSourceType(WikiConstants.SOURCE_AST);
                page.setContent(pagePlan.getContent());
                page.setSortOrder(pagePlan.getSortOrder());
                page.setRepoId(repoId);
                page.setRelPath(pagePlan.getRelPath());
                page.setDelFlag(0);
                pageMapper.insert(page);
                pageIdByRelPath.put(pagePlan.getRelPath(), page.getPageId());
                pagesCreated++;
            } else {
                WikiPage update = new WikiPage();
                update.setPageId(pagePlan.getExistingPageId());
                update.setTitle(pagePlan.getTitle());
                update.setContent(pagePlan.getContent());
                update.setSortOrder(pagePlan.getSortOrder());
                update.setDocType(WikiConstants.DOC_TYPE_CODE);
                update.setSourceType(WikiConstants.SOURCE_AST);
                update.setRepoId(repoId);
                update.setRelPath(pagePlan.getRelPath());
                pageMapper.updateById(update);
                pageIdByRelPath.put(pagePlan.getRelPath(), pagePlan.getExistingPageId());
                pagesUpdated++;
            }
        }

        int blocksUpserted = 0;
        for (AstImportPlan.BlockPlan blockPlan : plan.getBlocks()) {
            Long pageId = pageIdByRelPath.get(blockPlan.getRelPath());
            if (pageId == null) {
                throw new BusinessException("页面聚合失败：" + blockPlan.getRelPath());
            }
            WikiAstBlock block = toEntity(repoId, blockPlan.getBlockKey(), pageId, blockPlan.getItem(),
                    dto.getCommitId());
            if (blockPlan.getExistingBlockId() == null) {
                block.setDelFlag(0);
                baseMapper.insert(block);
            } else {
                // 全字段更新：本次清单中变为 null 的可选字段也要被清空，避免残留旧值
                block.setBlockId(blockPlan.getExistingBlockId());
                baseMapper.updateFieldsById(block);
            }
            blocksUpserted++;
        }

        // 未出现在本次清单中的既有有效块标记失效，只改状态，不物理删除
        int blocksStaled = 0;
        for (Long blockId : plan.getStaleBlockIds()) {
            blocksStaled += baseMapper.markStaleById(blockId);
        }

        return new WikiAstImportResultDTO(repoId, pagesCreated, pagesUpdated, blocksUpserted, blocksStaled);
    }

    @Override
    public List<WikiAstBlock> listBlocks(WikiAstBlockQueryDTO query) {
        if (query == null || query.getPageId() == null) {
            throw new BusinessException("页面ID不能为空");
        }
        String status = query.getStatus() == null ? null : query.getStatus().trim().toUpperCase(Locale.ROOT);
        if (status != null && !status.isEmpty() && !WikiConstants.AST_STATUSES.contains(status)) {
            throw new BusinessException("代码块状态不合法，仅支持 ACTIVE / STALE");
        }
        return baseMapper.selectByPageId(query.getPageId(), status == null || status.isEmpty() ? null : status);
    }

    /**
     * 解析目标空间：显式 spaceId 必须存在且有效；否则在有效空间中查找唯一的 CODE 空间。
     */
    private WikiSpace resolveSpace(Long spaceId) {
        if (spaceId != null) {
            WikiSpace space = spaceMapper.selectById(spaceId);
            pageTreeValidator.assertSpaceAvailable(space);
            return space;
        }
        List<WikiSpace> codeSpaces = spaceMapper.selectList(new LambdaQueryWrapper<WikiSpace>()
                .eq(WikiSpace::getSpaceType, WikiConstants.SPACE_TYPE_CODE));
        List<WikiSpace> usable = codeSpaces.stream()
                .filter(space -> space != null && space.getSpaceId() != null)
                .filter(space -> space.getDelFlag() == null || space.getDelFlag() != WikiConstants.DELETED)
                .filter(space -> space.getStatus() == null || space.getStatus() == WikiConstants.SPACE_STATUS_NORMAL)
                .toList();
        if (usable.isEmpty()) {
            throw new BusinessException("请先创建代码空间");
        }
        if (usable.size() > 1) {
            throw new BusinessException("存在多个代码空间，请指定 spaceId");
        }
        return usable.get(0);
    }

    private WikiAstBlock toEntity(String repoId, String blockKey, Long pageId, WikiAstBlockItemDTO item,
                                  String commitId) {
        WikiAstBlock block = new WikiAstBlock();
        block.setBlockKey(blockKey);
        block.setPageId(pageId);
        block.setRepoId(repoId);
        block.setRelPath(item.getRelPath());
        block.setLang(item.getLang());
        block.setModule(item.getModule());
        block.setSymbol(item.getSymbol());
        block.setSymbolKind(item.getSymbolKind());
        block.setClassSignature(item.getClassSignature());
        block.setStructuralId(item.getStructuralId());
        block.setStartLine(item.getStartLine());
        block.setEndLine(item.getEndLine());
        block.setContent(item.getContent());
        block.setContentHash(item.getContentHash());
        block.setCommitId(commitId);
        // 再次出现的块状态回到 ACTIVE
        block.setStatus(WikiConstants.AST_STATUS_ACTIVE);
        return block;
    }
}
