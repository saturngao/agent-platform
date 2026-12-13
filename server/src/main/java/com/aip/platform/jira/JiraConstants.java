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

    // ==================== Sprint 状态 ====================

    public static final String SPRINT_PLANNED = "PLANNED";
    public static final String SPRINT_ACTIVE = "ACTIVE";
    public static final String SPRINT_CLOSED = "CLOSED";

    // ==================== 看板 ====================

    /** 看板类型 */
    public static final String BOARD_SCRUM = "SCRUM";
    public static final String BOARD_KANBAN = "KANBAN";

    /** 泳道方式 */
    public static final String SWIMLANE_NONE = "NONE";
    public static final String SWIMLANE_ASSIGNEE = "ASSIGNEE";
    public static final String SWIMLANE_EPIC = "EPIC";
    public static final String SWIMLANE_PRIORITY = "PRIORITY";
    public static final String SWIMLANE_TYPE = "TYPE";

    // ==================== 协作：附件限制 ====================

    /** 单个附件大小上限（与全局 multipart max-file-size 一致） */
    public static final long MAX_ATTACHMENT_SIZE = 60L * 1024 * 1024;

    /** 单次请求附件合计上限（与全局 multipart max-request-size 一致） */
    public static final long MAX_ATTACHMENT_REQUEST_SIZE = 120L * 1024 * 1024;

    // ==================== 通知事件类型 ====================

    /** Issue 被指派 */
    public static final String EVENT_ASSIGNED = "ASSIGNED";
    /** Issue 被转迁 */
    public static final String EVENT_TRANSITIONED = "TRANSITIONED";
    /** 收到评论 */
    public static final String EVENT_COMMENTED = "COMMENTED";
    /** 被 @提及 */
    public static final String EVENT_MENTIONED = "MENTIONED";
    /** Sprint 启动/关闭 */
    public static final String EVENT_SPRINT = "SPRINT";
    /** Issue 逾期 */
    public static final String EVENT_OVERDUE = "OVERDUE";

    // ==================== 邮件通知偏好 ====================

    /** 个人邮件偏好参数键前缀（存 sys_config：jira.mail.prefs.{userId}，值为事件类型逗号串） */
    public static final String MAIL_PREF_KEY_PREFIX = "jira.mail.prefs.";

    /** 默认开启邮件通知的事件类型（仅 @提及与指派） */
    public static final String DEFAULT_MAIL_EVENTS = "MENTIONED,ASSIGNED";
}
