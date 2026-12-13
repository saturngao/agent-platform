package com.aip.platform.wiki.support;

import java.util.Set;

/**
 * wiki 域常量
 *
 * <p>与 knowledge 域完全隔离：只描述 wiki_* 表自身的取值集合。</p>
 */
public final class WikiConstants {

    /** 根页面的父页面标识 */
    public static final long ROOT_PARENT_ID = 0L;

    /** 逻辑删除标记 */
    public static final int DELETED = 2;

    /** 空间状态：正常 */
    public static final int SPACE_STATUS_NORMAL = 0;

    /** 空间状态：停用 */
    public static final int SPACE_STATUS_DISABLED = 1;

    /** 文档类型：PRD */
    public static final String DOC_TYPE_PRD = "PRD";

    /** 文档类型：方案 */
    public static final String DOC_TYPE_PLAN = "PLAN";

    /** 文档类型：会议纪要 */
    public static final String DOC_TYPE_MEETING = "MEETING";

    /** 文档类型：代码文档 */
    public static final String DOC_TYPE_CODE = "CODE";

    /** 允许的文档类型 */
    public static final Set<String> DOC_TYPES =
            Set.of(DOC_TYPE_PRD, DOC_TYPE_PLAN, DOC_TYPE_MEETING, DOC_TYPE_CODE);

    /** 来源类型：人工输入 */
    public static final String SOURCE_MANUAL = "MANUAL";

    /** 来源类型：AST 生成 */
    public static final String SOURCE_AST = "AST";

    /** 允许的来源类型 */
    public static final Set<String> SOURCE_TYPES = Set.of(SOURCE_MANUAL, SOURCE_AST);

    /** 空间类型：项目文档 */
    public static final String SPACE_TYPE_PROJECT = "PROJECT";

    /** 空间类型：代码文档 */
    public static final String SPACE_TYPE_CODE = "CODE";

    /** 允许的空间类型 */
    public static final Set<String> SPACE_TYPES = Set.of(SPACE_TYPE_PROJECT, SPACE_TYPE_CODE);

    /** AST 代码块状态：有效 */
    public static final String AST_STATUS_ACTIVE = "ACTIVE";

    /** AST 代码块状态：已失效（保留记录，不物理删除） */
    public static final String AST_STATUS_STALE = "STALE";

    /** 允许的 AST 代码块状态 */
    public static final Set<String> AST_STATUSES = Set.of(AST_STATUS_ACTIVE, AST_STATUS_STALE);

    private WikiConstants() {
    }
}
