package com.aip.platform.jira.jql;

import com.aip.platform.jira.entity.JiraField;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * JQL 字段白名单（design D6：内置字段 + 启用中的 jira_field.field_key）
 *
 * <p>内置字段支持中文别名；查询字段与排序字段分别走独立白名单，
 * 任何不在此名单中的字段在翻译期被拒绝（400）。</p>
 */
public final class JqlSchema {

    /** 查询字段：key（小写）→ 定义 */
    private final Map<String, JqlFieldDef> queryFields = new HashMap<>();

    /** 排序字段：key（小写）→ 固定列名（含表别名） */
    private static final Map<String, String> ORDER_COLUMNS = buildOrderColumns();

    /** 优先级业务序（HIGHEST 最高）——代码内固定片段，非用户输入 */
    private static final String PRIORITY_ORDER =
            "CASE j.priority WHEN 'HIGHEST' THEN 5 WHEN 'HIGH' THEN 4 WHEN 'MEDIUM' THEN 3"
                    + " WHEN 'LOW' THEN 2 WHEN 'LOWEST' THEN 1 ELSE 0 END";

    public JqlSchema(List<JiraField> enabledCustomFields) {
        registerBuiltins();
        if (enabledCustomFields != null) {
            for (JiraField field : enabledCustomFields) {
                if (field.getFieldKey() == null || field.getFieldType() == null) {
                    continue;
                }
                queryFields.put(field.getFieldKey().toLowerCase(Locale.ROOT),
                        JqlFieldDef.custom(field.getFieldId(), field.getFieldType()));
            }
        }
    }

    /**
     * 解析查询字段；未注册返回 null
     */
    public JqlFieldDef resolveQueryField(String name) {
        if (name == null) {
            return null;
        }
        return queryFields.get(name.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * 解析排序字段列名；未注册返回 null（自定义字段不支持排序）
     */
    public String resolveOrderColumn(String name) {
        if (name == null) {
            return null;
        }
        return ORDER_COLUMNS.get(name.trim().toLowerCase(Locale.ROOT));
    }

    /** 内置字段注册（英文 key + 中文别名） */
    private void registerBuiltins() {
        // 编号
        put("issue", "issueno", "issue_no", "编号",
                JqlFieldDef.string("j.issue_no", false));
        // 项目：project_key 或名称
        put("project", "项目", JqlFieldDef.idRef("j.project_id", "jira_project",
                "project_id", false, "project_key", "name"));
        // Issue 类型
        put("type", "issuetype", "issue_type", "类型",
                JqlFieldDef.idRef("j.issue_type_id", "jira_issue_type", "type_id", false, "name"));
        // 状态
        put("status", "状态", JqlFieldDef.idRef("j.status_id", "jira_status", "status_id",
                false, "name"));
        // 经办人 / 报告人：用户名或昵称
        put("assignee", "经办人", "处理人",
                JqlFieldDef.idRef("j.assignee_id", "sys_user", "user_id", true, "username", "nickname"));
        put("reporter", "报告人",
                JqlFieldDef.idRef("j.reporter_id", "sys_user", "user_id", true, "username", "nickname"));
        // 优先级
        put("priority", "优先级", JqlFieldDef.string("j.priority", true));
        // 标签（多值包含语义）
        put("label", "labels", "标签",
                JqlFieldDef.multiRef("j.label_ids", "jira_label", "label_id", "name"));
        // 组件 / Epic / Sprint
        put("component", "组件", JqlFieldDef.idRef("j.component_id", "jira_component",
                "component_id", true, "name"));
        put("epic", "史诗", JqlFieldDef.idRef("j.epic_id", "jira_epic", "epic_id", true, "name"));
        put("sprint", JqlFieldDef.idRef("j.sprint_id", "jira_sprint", "sprint_id", true, "name"));
        // 版本（修复版本 / 影响版本）
        put("version", "fixversion", "fix_version", "版本",
                JqlFieldDef.multiRef("j.fix_version_ids", "jira_version", "version_id", "name"));
        put("affectedversion", "affected_version", "影响版本",
                JqlFieldDef.multiRef("j.affected_version_ids", "jira_version", "version_id", "name"));
        // 创建 / 更新时间
        put("created", "createdate", "创建时间", JqlFieldDef.datetime("j.create_time"));
        put("updated", "更新时间", JqlFieldDef.datetime("j.update_time"));
        // 截止日期
        put("due", "duedate", "截止日期", JqlFieldDef.date("j.due_date"));
        // 标题 / 全文（标题+描述）
        put("title", "标题", JqlFieldDef.text("j.title"));
        put("text", JqlFieldDef.text("j.title", "j.description"));
    }

    private void put(String key, JqlFieldDef def) {
        queryFields.put(key.toLowerCase(Locale.ROOT), def);
    }

    private void put(String key1, String key2, JqlFieldDef def) {
        put(key1, def);
        put(key2, def);
    }

    private void put(String key1, String key2, String key3, JqlFieldDef def) {
        put(key1, def);
        put(key2, def);
        put(key3, def);
    }

    private void put(String key1, String key2, String key3, String key4, JqlFieldDef def) {
        put(key1, def);
        put(key2, def);
        put(key3, def);
        put(key4, def);
    }

    /**
     * 排序字段白名单：列名固定、可含联查别名（与 JiraIssueMapper.ISSUE_COLUMNS 的 JOIN 对齐）
     */
    private static Map<String, String> buildOrderColumns() {
        Map<String, String> map = new HashMap<>();
        map.put("issue", "j.issue_no");
        map.put("issueno", "j.issue_no");
        map.put("编号", "j.issue_no");
        map.put("project", "p.project_key");
        map.put("项目", "p.project_key");
        map.put("type", "t.name");
        map.put("类型", "t.name");
        map.put("status", "s.name");
        map.put("状态", "s.name");
        map.put("priority", PRIORITY_ORDER);
        map.put("优先级", PRIORITY_ORDER);
        map.put("assignee", "j.assignee_name");
        map.put("经办人", "j.assignee_name");
        map.put("reporter", "ur.nickname");
        map.put("报告人", "ur.nickname");
        map.put("component", "c.name");
        map.put("组件", "c.name");
        map.put("epic", "e.name");
        map.put("史诗", "e.name");
        map.put("sprint", "j.sprint_id");
        map.put("created", "j.create_time");
        map.put("创建时间", "j.create_time");
        map.put("updated", "j.update_time");
        map.put("更新时间", "j.update_time");
        map.put("due", "j.due_date");
        map.put("duedate", "j.due_date");
        map.put("截止日期", "j.due_date");
        map.put("title", "j.title");
        map.put("标题", "j.title");
        return map;
    }
}
