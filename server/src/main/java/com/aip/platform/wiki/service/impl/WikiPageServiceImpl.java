package com.aip.platform.wiki.service.impl;

import com.aip.platform.common.BusinessException;
import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.wiki.dto.WikiPageCreateDTO;
import com.aip.platform.wiki.dto.WikiPageMoveDTO;
import com.aip.platform.wiki.dto.WikiPageOrderDTO;
import com.aip.platform.wiki.dto.WikiPageQueryDTO;
import com.aip.platform.wiki.dto.WikiPageUpdateDTO;
import com.aip.platform.wiki.entity.WikiPage;
import com.aip.platform.wiki.entity.WikiSpace;
import com.aip.platform.wiki.mapper.WikiAttachmentMapper;
import com.aip.platform.wiki.mapper.WikiPageMapper;
import com.aip.platform.wiki.mapper.WikiSpaceMapper;
import com.aip.platform.wiki.service.IWikiPageService;
import com.aip.platform.wiki.support.DocTypeGuard;
import com.aip.platform.wiki.support.PageOrderApplier;
import com.aip.platform.wiki.support.PageTreeValidator;
import com.aip.platform.wiki.support.WikiConstants;
import com.aip.platform.wiki.support.WikiPageQueryFilter;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.function.Function;

/**
 * 页面服务实现
 *
 * <p>页面树约束全部委托给纯逻辑组件（{@link PageTreeValidator} / {@link PageOrderApplier} /
 * {@link DocTypeGuard}）；正文按 Markdown 原文保存，不做转义或清洗改写。</p>
 */
@Service
@RequiredArgsConstructor
public class WikiPageServiceImpl extends ServiceImpl<WikiPageMapper, WikiPage> implements IWikiPageService {

    private final WikiSpaceMapper spaceMapper;

    private final PageTreeValidator pageTreeValidator;

    private final PageOrderApplier pageOrderApplier;

    private final DocTypeGuard docTypeGuard;

    private final WikiPageQueryFilter pageQueryFilter;

    private final WikiAttachmentMapper attachmentMapper;

    @Override
    public PageResult<WikiPage> selectPage(PageQuery query, WikiPageQueryDTO params) {
        PageQuery effective = query == null ? new PageQuery() : query;
        WikiPageQueryDTO q = pageQueryFilter.normalize(params);
        IPage<WikiPage> page = baseMapper.selectPageByQuery(
                new Page<>(effective.getPageNum(), effective.getPageSize()), q);
        return PageResult.of(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize());
    }

    @Override
    public List<WikiPage> listTree(Long spaceId) {
        if (spaceId == null) {
            throw new BusinessException("空间ID不能为空");
        }
        return baseMapper.selectValidBySpaceId(spaceId);
    }

    @Override
    public WikiPage getPage(Long pageId) {
        return requirePage(pageId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createPage(WikiPageCreateDTO dto) {
        if (dto == null) {
            throw new BusinessException("页面参数不能为空");
        }
        if (dto.getSpaceId() == null) {
            throw new BusinessException("空间ID不能为空");
        }
        WikiSpace space = requireUsableSpace(dto.getSpaceId());

        String title = dto.getTitle() == null ? "" : dto.getTitle().trim();
        if (title.isEmpty()) {
            throw new BusinessException("页面标题不能为空");
        }
        String docType = docTypeGuard.requireDocType(dto.getDocType());

        long parentId = normalizeParent(dto.getParentId());
        if (parentId != WikiConstants.ROOT_PARENT_ID) {
            WikiPage parent = requirePage(parentId);
            pageTreeValidator.assertParentInSameSpace(parent, space.getSpaceId());
        }
        pageTreeValidator.assertNoSiblingDuplicate(
                baseMapper.selectValidBySpaceId(space.getSpaceId()), parentId, title, null);

        WikiPage page = new WikiPage();
        page.setSpaceId(space.getSpaceId());
        page.setParentId(parentId);
        page.setTitle(title);
        page.setDocType(docType);
        page.setSourceType(docTypeGuard.manualSourceType());
        page.setContent(dto.getContent());
        page.setSortOrder(dto.getSortOrder() == null ? 0 : dto.getSortOrder());
        page.setDelFlag(0);
        baseMapper.insert(page);
        return page.getPageId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updatePage(WikiPageUpdateDTO dto) {
        if (dto == null || dto.getPageId() == null) {
            throw new BusinessException("页面ID不能为空");
        }
        WikiPage existing = requirePage(dto.getPageId());
        docTypeGuard.assertManualEditable(existing);

        String title = dto.getTitle() == null ? "" : dto.getTitle().trim();
        if (title.isEmpty()) {
            throw new BusinessException("页面标题不能为空");
        }
        String docType = docTypeGuard.requireDocType(dto.getDocType());
        long newParentId = dto.getParentId() == null ? normalizeParent(existing.getParentId()) : dto.getParentId();

        if (newParentId != WikiConstants.ROOT_PARENT_ID) {
            WikiPage parent = requirePage(newParentId);
            pageTreeValidator.assertParentInSameSpace(parent, existing.getSpaceId());
            pageTreeValidator.assertMoveAllowed(existing.getPageId(), newParentId, parentIdResolver());
        }
        pageTreeValidator.assertNoSiblingDuplicate(
                baseMapper.selectValidBySpaceId(existing.getSpaceId()), newParentId, title, existing.getPageId());

        WikiPage update = new WikiPage();
        update.setPageId(existing.getPageId());
        update.setTitle(title);
        update.setDocType(docType);
        // Markdown 正文原样保存，不做转义或清洗改写
        update.setContent(dto.getContent());
        update.setParentId(newParentId);
        update.setSortOrder(dto.getSortOrder());
        baseMapper.updateById(update);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void movePage(WikiPageMoveDTO dto) {
        if (dto == null || dto.getPageId() == null) {
            throw new BusinessException("页面ID不能为空");
        }
        if (dto.getParentId() == null) {
            throw new BusinessException("父页面ID不能为空");
        }
        WikiPage existing = requirePage(dto.getPageId());
        docTypeGuard.assertManualEditable(existing);

        long newParentId = dto.getParentId();
        if (newParentId != WikiConstants.ROOT_PARENT_ID) {
            WikiPage parent = requirePage(newParentId);
            pageTreeValidator.assertParentInSameSpace(parent, existing.getSpaceId());
            pageTreeValidator.assertMoveAllowed(existing.getPageId(), newParentId, parentIdResolver());
        }
        pageTreeValidator.assertNoSiblingDuplicate(
                baseMapper.selectValidBySpaceId(existing.getSpaceId()), newParentId, existing.getTitle(),
                existing.getPageId());

        WikiPage update = new WikiPage();
        update.setPageId(existing.getPageId());
        update.setParentId(newParentId);
        baseMapper.updateById(update);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void orderPages(WikiPageOrderDTO dto) {
        if (dto == null || dto.getParentId() == null || dto.getPageIds() == null || dto.getPageIds().isEmpty()) {
            throw new BusinessException("父页面ID和有序页面列表不能为空");
        }
        List<WikiPage> pages = baseMapper.selectBatchIds(dto.getPageIds());
        for (WikiPage page : pages) {
            docTypeGuard.assertManualEditable(page);
        }
        List<WikiPage> ordered = pageOrderApplier.apply(pages, dto.getParentId(), dto.getPageIds());
        for (WikiPage page : ordered) {
            WikiPage update = new WikiPage();
            update.setPageId(page.getPageId());
            // 只写回排序值，不改变父子关系
            update.setSortOrder(page.getSortOrder());
            baseMapper.updateById(update);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deletePage(Long pageId) {
        WikiPage existing = requirePage(pageId);
        pageTreeValidator.assertPageHasNoChildren(
                baseMapper.selectValidByParentId(existing.getPageId()), existing.getPageId());
        // @TableLogic 逻辑删除；AST 页面删除不做额外限制
        baseMapper.deleteById(existing.getPageId());
        // 同一事务内连带逻辑删除该页面的全部有效附件（磁盘文件不随之删除）
        attachmentMapper.markDeletedByPageId(existing.getPageId());
    }

    private WikiSpace requireUsableSpace(Long spaceId) {
        WikiSpace space = spaceMapper.selectById(spaceId);
        pageTreeValidator.assertSpaceAvailable(space);
        return space;
    }

    private WikiPage requirePage(Long pageId) {
        if (pageId == null) {
            throw new BusinessException("页面ID不能为空");
        }
        WikiPage page = baseMapper.selectById(pageId);
        if (page == null || (page.getDelFlag() != null && page.getDelFlag() == WikiConstants.DELETED)) {
            throw new BusinessException("页面不存在或已被删除");
        }
        return page;
    }

    /**
     * 沿 parent_id 向上回溯祖先链所需的父页面解析器（不做数据库递归查询）。
     */
    private Function<Long, Long> parentIdResolver() {
        return id -> {
            WikiPage page = baseMapper.selectById(id);
            return page == null ? null : page.getParentId();
        };
    }

    private long normalizeParent(Long parentId) {
        return parentId == null ? WikiConstants.ROOT_PARENT_ID : parentId;
    }
}
