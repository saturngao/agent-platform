package com.aip.platform.jira.jql;

/**
 * JQL 可查询字段定义（白名单条目，design D6）
 *
 * <p>内置字段按 {@link Kind} 归类决定翻译方式；自定义字段为 {@link Kind#CUSTOM}，
 * 携带 fieldId 与字段类型，翻译为 {@code jira_field_value} EXISTS 子查询。</p>
 */
public final class JqlFieldDef {

    /** 字段翻译类别 */
    public enum Kind {
        /** 单列字符串（编号、优先级） */
        STRING,
        /** 可模糊搜索的文本（标题 / 标题+描述） */
        TEXT_SEARCH,
        /** 名称需经引用表解析为 ID 的单值列（项目、状态、经办人等） */
        ID_REF,
        /** 逗号分隔多值列（标签、版本），= / in 为「包含任一值」语义 */
        MULTI_REF,
        /** 日期时间列（创建/更新时间），按天比较 */
        DATETIME,
        /** 日期列（截止日期） */
        DATE,
        /** 自定义字段（jira_field_value 行式 EAV，design D7） */
        CUSTOM
    }

    public final Kind kind;
    /** STRING/TEXT_SEARCH/DATETIME/DATE/ID_REF/MULTI_REF：主体列（含表别名，如 j.issue_no） */
    public final String column;
    /** TEXT_SEARCH：参与搜索的全部列 */
    public final String[] searchColumns;
    /** ID_REF/MULTI_REF：引用表名（如 jira_status） */
    public final String refTable;
    /** ID_REF/MULTI_REF：引用表 ID 列（如 status_id） */
    public final String refIdColumn;
    /** ID_REF/MULTI_REF：名称匹配列（sys_user 特殊：username/nickname 双列匹配） */
    public final String[] refNameColumns;
    /** MULTI_REF：Issue 表上的逗号分隔列表列（如 j.label_ids） */
    public final String listColumn;
    /** ID_REF：列是否可空（影响 != / not in 是否并入「为空」行） */
    public final boolean nullable;
    /** 值是否统一转大写（优先级） */
    public final boolean upperValue;
    /** CUSTOM：字段ID */
    public final Long customFieldId;
    /** CUSTOM：TEXT/NUMBER/DATE/SELECT/MULTI_SELECT/USER */
    public final String customType;

    private JqlFieldDef(Kind kind, String column, String[] searchColumns, String refTable,
                        String refIdColumn, String[] refNameColumns, String listColumn,
                        boolean nullable, boolean upperValue, Long customFieldId, String customType) {
        this.kind = kind;
        this.column = column;
        this.searchColumns = searchColumns;
        this.refTable = refTable;
        this.refIdColumn = refIdColumn;
        this.refNameColumns = refNameColumns;
        this.listColumn = listColumn;
        this.nullable = nullable;
        this.upperValue = upperValue;
        this.customFieldId = customFieldId;
        this.customType = customType;
    }

    /** 单列字符串字段（issue_no、priority） */
    public static JqlFieldDef string(String column, boolean upperValue) {
        return new JqlFieldDef(Kind.STRING, column, null, null, null, null, null,
                false, upperValue, null, null);
    }

    /** 可模糊搜索文本（title / text） */
    public static JqlFieldDef text(String... columns) {
        return new JqlFieldDef(Kind.TEXT_SEARCH, columns[0], columns, null, null, null, null,
                true, false, null, null);
    }

    /** 名称解析为 ID 的单值引用字段 */
    public static JqlFieldDef idRef(String column, String table, String idColumn,
                                    boolean nullable, String... nameColumns) {
        return new JqlFieldDef(Kind.ID_REF, column, null, table, idColumn, nameColumns, null,
                nullable, false, null, null);
    }

    /** 逗号分隔多值引用字段（标签、版本） */
    public static JqlFieldDef multiRef(String listColumn, String table, String idColumn,
                                       String nameColumn) {
        return new JqlFieldDef(Kind.MULTI_REF, listColumn, null, table, idColumn,
                new String[]{nameColumn}, listColumn, true, false, null, null);
    }

    /** 日期时间字段（创建/更新时间） */
    public static JqlFieldDef datetime(String column) {
        return new JqlFieldDef(Kind.DATETIME, column, null, null, null, null, null,
                false, false, null, null);
    }

    /** 日期字段（截止日期） */
    public static JqlFieldDef date(String column) {
        return new JqlFieldDef(Kind.DATE, column, null, null, null, null, null,
                true, false, null, null);
    }

    /** 自定义字段（启用中的 jira_field） */
    public static JqlFieldDef custom(Long fieldId, String fieldType) {
        return new JqlFieldDef(Kind.CUSTOM, null, null, null, null, null, null,
                true, false, fieldId, fieldType);
    }
}
