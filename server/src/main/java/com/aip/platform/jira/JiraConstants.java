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

    // ==================== 版本（Release）状态 ====================

    public static final String VERSION_UNRELEASED = "UNRELEASED";
    public static final String VERSION_RELEASED = "RELEASED";
    public static final String VERSION_ARCHIVED = "ARCHIVED";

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

    // ==================== 变更历史来源 ====================

    /** 列表/详情页按钮转迁 */
    public static final String SOURCE_LIST = "LIST";
    /** 看板拖拽转迁 */
    public static final String SOURCE_BOARD = "BOARD";
    /** 批量转迁 */
    public static final String SOURCE_BULK = "BULK";
    /** 自动化规则动作 */
    public static final String SOURCE_AUTOMATION = "AUTOMATION";
    /** 导入 */
    public static final String SOURCE_IMPORT = "IMPORT";

    /** 变更历史来源中文标签 */
    public static final java.util.Map<String, String> SOURCE_LABELS = java.util.Map.of(
            SOURCE_LIST, "列表按钮",
            SOURCE_BOARD, "看板拖拽",
            SOURCE_BULK, "批量",
            SOURCE_AUTOMATION, "自动化规则",
            SOURCE_IMPORT, "导入");

    // ==================== 自动化规则 ====================

    /** 触发器：Issue 创建 */
    public static final String TRIGGER_CREATED = "CREATED";
    /** 触发器：状态转迁 */
    public static final String TRIGGER_TRANSITIONED = "TRANSITIONED";
    /** 触发器：指派变更 */
    public static final String TRIGGER_ASSIGNED = "ASSIGNED";
    /** 触发器：评论添加 */
    public static final String TRIGGER_COMMENTED = "COMMENTED";
    public static final java.util.Set<String> AUTOMATION_TRIGGERS = java.util.Set.of(
            TRIGGER_CREATED, TRIGGER_TRANSITIONED, TRIGGER_ASSIGNED, TRIGGER_COMMENTED);

    /** 动作：设置字段值（priority/assignee_id/label_ids 等） */
    public static final String ACTION_SET_FIELD = "SET_FIELD";
    /** 动作：转迁状态 */
    public static final String ACTION_TRANSITION = "TRANSITION";
    /** 动作：发送通知 */
    public static final String ACTION_NOTIFY = "NOTIFY";
    /** 动作：调用 webhook */
    public static final String ACTION_WEBHOOK = "WEBHOOK";
    public static final java.util.Set<String> AUTOMATION_ACTIONS = java.util.Set.of(
            ACTION_SET_FIELD, ACTION_TRANSITION, ACTION_NOTIFY, ACTION_WEBHOOK);

    // ==================== Webhook ====================

    /** Webhook 推送固定尝试次数（含首次，1 次首发 + 2 次重试） */
    public static final int WEBHOOK_MAX_ATTEMPTS = 3;

    /** Webhook 重试间隔（毫秒） */
    public static final long WEBHOOK_RETRY_INTERVAL_MS = 1000L;

    /** Webhook 签名头（X-Jira-Signature = HMAC-SHA256(secret, body) 的十六进制小写） */
    public static final String WEBHOOK_SIGNATURE_HEADER = "X-Jira-Signature";

    /** Webhook 事件类型头 */
    public static final String WEBHOOK_EVENT_HEADER = "X-Jira-Event";

    // ==================== 工作流触发 ====================

    /** 转迁触发工作流的业务单号前缀：bizNo = JIRA-ISSUE-{issueId} */
    public static final String WF_BIZ_NO_PREFIX = "JIRA-ISSUE-";

    /** 工作流执行失败通知事件类型 */
    public static final String EVENT_WORKFLOW_FAIL = "WORKFLOW_FAIL";

    // ==================== 工时与 work 桥接 ====================

    /** 工时同步工作日志开关（存 sys_config：jira.worklog.sync，值 true/false，默认关） */
    public static final String WORKLOG_SYNC_KEY = "jira.worklog.sync";

    // ==================== 邮件通知偏好 ====================

    /** 个人邮件偏好参数键前缀（存 sys_config：jira.mail.prefs.{userId}，值为事件类型逗号串） */
    public static final String MAIL_PREF_KEY_PREFIX = "jira.mail.prefs.";

    /** 默认开启邮件通知的事件类型（仅 @提及与指派） */
    public static final String DEFAULT_MAIL_EVENTS = "MENTIONED,ASSIGNED";
}
