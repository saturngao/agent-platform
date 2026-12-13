package com.aip.platform.wiki.support;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.entity.WikiPage;

import java.util.Locale;

/**
 * 文档类型校验与 AST 页面只读守卫（纯逻辑组件）
 *
 * <p>可直接 {@code new}，不依赖 Spring、数据库或 Mapper。</p>
 */
public class DocTypeGuard {

    /**
     * 校验并归一化文档类型：缺失或不在 PRD / PLAN / MEETING / CODE 集合内一律拒绝。
     *
     * @return 归一化后的文档类型（大写、去除首尾空白）
     */
    public String requireDocType(String docType) {
        String normalized = docType == null ? "" : docType.trim().toUpperCase(Locale.ROOT);
        if (!WikiConstants.DOC_TYPES.contains(normalized)) {
            throw new BusinessException("文档类型不合法，仅支持 PRD / PLAN / MEETING / CODE");
        }
        return normalized;
    }

    /**
     * AST 来源页面只读守卫：任何人工更新（正文编辑 / 移动 / 排序）一律拒绝。
     */
    public void assertManualEditable(WikiPage page) {
        if (page == null) {
            throw new BusinessException("页面不存在或已被删除");
        }
        assertManualEditable(page.getSourceType());
    }

    /**
     * AST 来源页面只读守卫（按来源类型判定）。
     */
    public void assertManualEditable(String sourceType) {
        String normalized = sourceType == null ? "" : sourceType.trim();
        if (WikiConstants.SOURCE_AST.equalsIgnoreCase(normalized)) {
            throw new BusinessException("该页面由 AST 生成，不支持人工编辑");
        }
    }

    /**
     * 人工创建页面固定使用的来源类型。
     */
    public String manualSourceType() {
        return WikiConstants.SOURCE_MANUAL;
    }
}
