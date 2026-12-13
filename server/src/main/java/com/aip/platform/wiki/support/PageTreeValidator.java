package com.aip.platform.wiki.support;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.entity.WikiPage;
import com.aip.platform.wiki.entity.WikiSpace;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * 页面树约束纯逻辑组件
 *
 * <p>可直接 {@code new}，不依赖 Spring、数据库或 Mapper：同级同名判定、父页面同空间校验、
 * 移动环路检测（沿 parent_id 向上回溯祖先链）、删除保护与空间可用性判定。</p>
 */
public class PageTreeValidator {

    /** 根页面的父页面标识 */
    public static final long ROOT_PARENT_ID = WikiConstants.ROOT_PARENT_ID;

    /** 祖先链回溯上限，防止脏数据导致无限循环 */
    private static final int MAX_ANCESTOR_DEPTH = 1000;

    /**
     * 校验空间可用：必须存在、未逻辑删除且未停用。
     */
    public void assertSpaceAvailable(WikiSpace space) {
        if (space == null || isDeleted(space.getDelFlag())) {
            throw new BusinessException("空间不可用");
        }
        if (space.getStatus() != null && space.getStatus() != WikiConstants.SPACE_STATUS_NORMAL) {
            throw new BusinessException("空间不可用");
        }
    }

    /**
     * 校验同一空间同一父页面下不存在同名有效页面。
     *
     * @param pages         候选页面（通常是该空间内的有效页面；组件内部再按 parentId 过滤）
     * @param parentId      目标父页面标识，根页面传 0
     * @param title         待写入的标题
     * @param excludePageId 改名时排除自身，可为 null
     */
    public void assertNoSiblingDuplicate(List<WikiPage> pages, Long parentId, String title, Long excludePageId) {
        String normalizedTitle = title == null ? "" : title.trim();
        if (normalizedTitle.isEmpty()) {
            throw new BusinessException("页面标题不能为空");
        }
        if (pages == null) {
            return;
        }
        long targetParent = normalizeParent(parentId);
        for (WikiPage page : pages) {
            if (page == null || page.getPageId() == null || isDeleted(page.getDelFlag())) {
                continue;
            }
            if (excludePageId != null && excludePageId.equals(page.getPageId())) {
                continue;
            }
            if (normalizeParent(page.getParentId()) != targetParent) {
                continue;
            }
            String existingTitle = page.getTitle() == null ? "" : page.getTitle().trim();
            if (normalizedTitle.equals(existingTitle)) {
                throw new BusinessException("同级已存在同名页面");
            }
        }
    }

    /**
     * 校验父页面存在且属于同一空间。
     */
    public void assertParentInSameSpace(WikiPage parent, Long spaceId) {
        if (parent == null || isDeleted(parent.getDelFlag())) {
            throw new BusinessException("父页面不存在");
        }
        if (spaceId == null || !spaceId.equals(parent.getSpaceId())) {
            throw new BusinessException("父页面不属于该空间");
        }
    }

    /**
     * 校验移动不会形成层级环路：沿 parent_id 自目标父页面向上回溯祖先链，
     * 若回溯到页面自身则说明目标是自身或其后代。
     *
     * @param pageId           被移动的页面
     * @param newParentId      目标父页面，根页面传 0
     * @param parentIdResolver 给定页面ID返回其 parent_id，未知页面返回 null
     */
    public void assertMoveAllowed(Long pageId, Long newParentId, Function<Long, Long> parentIdResolver) {
        if (pageId == null) {
            throw new BusinessException("页面ID不能为空");
        }
        if (newParentId == null) {
            throw new BusinessException("父页面不合法");
        }
        if (pageId.equals(newParentId)) {
            throw new BusinessException("父页面不合法：不能将页面移动到自身之下");
        }
        if (newParentId.longValue() == ROOT_PARENT_ID) {
            return;
        }

        Set<Long> visited = new HashSet<>();
        Long current = newParentId;
        int depth = 0;
        while (current != null && current.longValue() != ROOT_PARENT_ID) {
            if (pageId.equals(current)) {
                throw new BusinessException("移动会形成层级环路：目标父页面是该页面的后代");
            }
            if (!visited.add(current) || ++depth > MAX_ANCESTOR_DEPTH) {
                // 既有数据已成环，终止回溯，交由调用方按普通移动处理
                return;
            }
            current = parentIdResolver == null ? null : parentIdResolver.apply(current);
        }
    }

    /**
     * 校验页面没有有效子页面（删除保护）。
     */
    public void assertPageHasNoChildren(List<WikiPage> pages, Long pageId) {
        if (pageId == null) {
            throw new BusinessException("页面ID不能为空");
        }
        if (pages == null) {
            return;
        }
        for (WikiPage page : pages) {
            if (page == null || page.getPageId() == null || isDeleted(page.getDelFlag())) {
                continue;
            }
            if (pageId.equals(page.getParentId())) {
                throw new BusinessException("该页面仍包含有效子页面，请先处理子页面");
            }
        }
    }

    /**
     * 校验空间内没有有效页面（空间删除保护）。
     */
    public void assertSpaceHasNoPages(List<WikiPage> pages) {
        if (pages == null) {
            return;
        }
        for (WikiPage page : pages) {
            if (page == null || page.getPageId() == null || isDeleted(page.getDelFlag())) {
                continue;
            }
            throw new BusinessException("空间内仍存在有效页面，请先处理空间内的页面");
        }
    }

    private long normalizeParent(Long parentId) {
        return parentId == null ? ROOT_PARENT_ID : parentId;
    }

    private boolean isDeleted(Integer delFlag) {
        return delFlag != null && delFlag == WikiConstants.DELETED;
    }
}
