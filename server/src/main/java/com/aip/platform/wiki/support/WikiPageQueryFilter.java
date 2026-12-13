package com.aip.platform.wiki.support;

import com.aip.platform.wiki.dto.WikiPageQueryDTO;
import com.aip.platform.wiki.entity.WikiPage;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 页面组合过滤纯逻辑组件
 *
 * <p>可直接 {@code new}。{@link #normalize(WikiPageQueryDTO)} 供服务层在调用
 * {@code WikiPageMapper.selectPageByQuery} 之前归一化查询条件（空白条件视为不过滤）；
 * {@link #matches(WikiPage, WikiPageQueryDTO)} / {@link #filter(List, WikiPageQueryDTO)}
 * 是与注解 SQL 中 {@code <if>} 条件逐条对应的内存实现，用于单测锁定组合过滤语义。</p>
 */
public class WikiPageQueryFilter {

    /**
     * 归一化查询条件：空白字符串转 null（不过滤），文档类型与来源类型转大写，标题去首尾空白。
     */
    public WikiPageQueryDTO normalize(WikiPageQueryDTO query) {
        WikiPageQueryDTO normalized = query == null ? new WikiPageQueryDTO() : query;
        normalized.setDocType(normalizeToken(normalized.getDocType()));
        normalized.setSourceType(normalizeToken(normalized.getSourceType()));
        normalized.setTitle(trimToNull(normalized.getTitle()));
        return normalized;
    }

    /**
     * 判断单个有效页面是否同时满足全部非空条件。
     */
    public boolean matches(WikiPage page, WikiPageQueryDTO query) {
        if (page == null || page.getPageId() == null) {
            return false;
        }
        if (page.getDelFlag() != null && page.getDelFlag() == WikiConstants.DELETED) {
            return false;
        }
        WikiPageQueryDTO q = normalize(query == null ? new WikiPageQueryDTO() : copyOf(query));
        if (q.getSpaceId() != null && !q.getSpaceId().equals(page.getSpaceId())) {
            return false;
        }
        if (q.getDocType() != null && !q.getDocType().equals(page.getDocType())) {
            return false;
        }
        if (q.getSourceType() != null && !q.getSourceType().equals(page.getSourceType())) {
            return false;
        }
        if (q.getTitle() != null) {
            String title = page.getTitle() == null ? "" : page.getTitle();
            if (!title.contains(q.getTitle())) {
                return false;
            }
        }
        return true;
    }

    /**
     * 内存组合过滤（与注解 SQL 条件一致）。
     */
    public List<WikiPage> filter(List<WikiPage> pages, WikiPageQueryDTO query) {
        List<WikiPage> matched = new ArrayList<>();
        if (pages == null) {
            return matched;
        }
        WikiPageQueryDTO q = normalize(copyOf(query));
        for (WikiPage page : pages) {
            if (matches(page, q)) {
                matched.add(page);
            }
        }
        return matched;
    }

    private WikiPageQueryDTO copyOf(WikiPageQueryDTO query) {
        WikiPageQueryDTO copy = new WikiPageQueryDTO();
        if (query == null) {
            return copy;
        }
        copy.setSpaceId(query.getSpaceId());
        copy.setDocType(query.getDocType());
        copy.setSourceType(query.getSourceType());
        copy.setTitle(query.getTitle());
        return copy;
    }

    private String normalizeToken(String value) {
        String trimmed = trimToNull(value);
        return trimmed == null ? null : trimmed.toUpperCase(Locale.ROOT);
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
