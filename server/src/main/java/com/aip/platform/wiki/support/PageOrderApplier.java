package com.aip.platform.wiki.support;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.entity.WikiPage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 同级页面排序纯逻辑组件
 *
 * <p>可直接 {@code new}，不依赖 Spring、数据库或 Mapper：校验全部提交 ID 属于同一父页面后，
 * 按提交顺序写回 sort_order；只改写排序值，不改变父子关系、空间或标题。</p>
 */
public class PageOrderApplier {

    /**
     * 按提交顺序重排同级页面。
     *
     * @param pages          待排序页面（调用方按 pageIds 查询得到）
     * @param parentId       目标父页面标识，根页面传 0
     * @param orderedPageIds 有序页面ID
     * @return 已写入 sort_order 的有序页面
     */
    public List<WikiPage> apply(List<WikiPage> pages, Long parentId, List<Long> orderedPageIds) {
        if (parentId == null || orderedPageIds == null || orderedPageIds.isEmpty()) {
            throw new BusinessException("父页面ID和有序页面列表不能为空");
        }
        if (pages == null || pages.isEmpty()) {
            throw new BusinessException("待排序页面不存在");
        }

        long targetParent = parentId;
        Map<Long, WikiPage> byId = new HashMap<>();
        for (WikiPage page : pages) {
            if (page == null || page.getPageId() == null) {
                throw new BusinessException("存在不属于该父页面的页面");
            }
            long pageParent = page.getParentId() == null ? WikiConstants.ROOT_PARENT_ID : page.getParentId();
            if (pageParent != targetParent) {
                throw new BusinessException("存在不属于该父页面的页面");
            }
            byId.put(page.getPageId(), page);
        }

        List<WikiPage> ordered = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (Long pageId : orderedPageIds) {
            if (pageId == null || !byId.containsKey(pageId)) {
                throw new BusinessException("页面ID不存在或不属于该父页面");
            }
            if (!seen.add(pageId)) {
                throw new BusinessException("页面ID不能重复");
            }
            WikiPage page = byId.get(pageId);
            if (page.getDelFlag() != null && page.getDelFlag() == WikiConstants.DELETED) {
                throw new BusinessException("已删除页面不能参与排序");
            }
            ordered.add(page);
        }

        for (int i = 0; i < ordered.size(); i++) {
            ordered.get(i).setSortOrder(i);
        }
        return ordered;
    }
}
