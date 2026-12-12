package com.aip.platform.jira;

/**
 * JIRA 模块公共常量
 */
public final class JiraConstants {

    private JiraConstants() {
    }

    // ==================== 项目 ====================

    /** 项目状态：启用 */
    public static final String PROJECT_ENABLED = "ENABLED";
    /** 项目状态：停用 */
    public static final String PROJECT_DISABLED = "DISABLED";
    /** 项目状态：已归档（只读） */
    public static final String PROJECT_ARCHIVED = "ARCHIVED";

    // ==================== 项目成员角色 ====================

    /** 项目管理员 */
    public static final String ROLE_ADMIN = "ADMIN";
    /** 普通成员 */
    public static final String ROLE_MEMBER = "MEMBER";
    /** 访客（只读） */
    public static final String ROLE_GUEST = "GUEST";

    // ==================== 状态类别 ====================

    public static final String CATEGORY_TODO = "TODO";
    public static final String CATEGORY_DOING = "DOING";
    public static final String CATEGORY_DONE = "DONE";

    // ==================== Issue 关联类型 ====================

    public static final String LINK_BLOCKS = "BLOCKS";
    public static final String LINK_DUPLICATES = "DUPLICATES";
    public static final String LINK_RELATES = "RELATES";

    // ==================== 优先级 ====================

    /** 优先级取值：HIGHEST / HIGH / MEDIUM / LOW / LOWEST */
    public static final String DEFAULT_PRIORITY = "MEDIUM";

    // ==================== 自定义字段类型 ====================

    public static final String FIELD_TEXT = "TEXT";
    public static final String FIELD_NUMBER = "NUMBER";
    public static final String FIELD_DATE = "DATE";
    public static final String FIELD_SELECT = "SELECT";
    public static final String FIELD_MULTI_SELECT = "MULTI_SELECT";
    public static final String FIELD_USER = "USER";


    // ==================== 排序键 ====================

    /** Backlog/Sprint rank 相邻卡片的默认间距 */
    public static final double RANK_GAP = 1000.0;
}
