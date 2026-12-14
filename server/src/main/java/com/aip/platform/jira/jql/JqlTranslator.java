package com.aip.platform.jira.jql;

import com.aip.platform.common.BusinessException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;

/**
 * AST → 受控查询条件翻译器（design D6）
 *
 * <p>翻译产物 {@link JqlCondition}：SQL 片段只包含代码内固定的列名与子查询模板，
 * 用户输入全部以 {@code #{jqlParams[N]}} 预编译参数出现，永不拼接进 SQL 文本。
 * 字段走 {@link JqlSchema} 白名单；值的类型化（数字/日期）在此校验。</p>
 */
public final class JqlTranslator {

    private final JqlSchema schema;

    public JqlTranslator(JqlSchema schema) {
        this.schema = schema;
    }

    /**
     * 翻译完整查询
     */
    public JqlCondition translate(JqlAst.JqlQuery query) {
        List<Object> params = new ArrayList<>();
        String where = query.where == null ? null : render(query.where, params);
        String order = renderOrderBy(query.orderBy);
        return new JqlCondition(where, params, order);
    }

    // ==================== 表达式渲染 ====================

    private String render(JqlAst node, List<Object> params) {
        if (node instanceof JqlAst.AndNode and) {
            return "(" + render(and.left, params) + " AND " + render(and.right, params) + ")";
        }
        if (node instanceof JqlAst.OrNode or) {
            return "(" + render(or.left, params) + " OR " + render(or.right, params) + ")";
        }
        if (node instanceof JqlAst.NotNode not) {
            return "NOT (" + render(not.expr, params) + ")";
        }
        if (node instanceof JqlAst.ConditionNode cond) {
            return renderCondition(cond, params);
        }
        throw new BusinessException(400, "JQL 内部错误：未知表达式节点");
    }

    private String renderCondition(JqlAst.ConditionNode cond, List<Object> params) {
        JqlFieldDef def = schema.resolveQueryField(cond.field);
        if (def == null) {
            throw new BusinessException(400, "JQL 字段错误：「" + cond.field
                    + "」不是可查询字段（位置 " + (cond.fieldPos + 1) + "）");
        }
        return switch (def.kind) {
            case STRING -> renderString(def, cond, params);
            case TEXT_SEARCH -> renderTextSearch(def, cond, params);
            case ID_REF -> renderIdRef(def, cond, params);
            case MULTI_REF -> renderMultiRef(def, cond, params);
            case DATETIME -> renderDatetime(def, cond, params);
            case DATE -> renderDate(def, cond, params);
            case CUSTOM -> renderCustom(def, cond, params);
        };
    }

    // ==================== 内置字段类别 ====================

    /** 单列字符串：编号、优先级 */
    private String renderString(JqlFieldDef def, JqlAst.ConditionNode cond, List<Object> params) {
        String col = def.column;
        switch (cond.op) {
            case EQ -> { return col + " = " + ph(normalizeValue(def, cond.values.get(0)), params); }
            case NE -> { return col + " != " + ph(normalizeValue(def, cond.values.get(0)), params); }
            case IN -> { return col + " IN (" + phList(normalizeValues(def, cond.values), params) + ")"; }
            case NOT_IN -> { return col + " NOT IN (" + phList(normalizeValues(def, cond.values), params) + ")"; }
            case CONTAINS -> { return col + " LIKE CONCAT('%', " + ph(cond.values.get(0), params) + ", '%')"; }
            case IS_EMPTY -> { return "(" + col + " IS NULL OR " + col + " = '')"; }
            case IS_NOT_EMPTY -> { return "(" + col + " IS NOT NULL AND " + col + " != '')"; }
            default -> throw unsupported(def, cond);
        }
    }

    /** 可模糊搜索文本：标题 / 标题+描述 */
    private String renderTextSearch(JqlFieldDef def, JqlAst.ConditionNode cond, List<Object> params) {
        String[] cols = def.searchColumns;
        switch (cond.op) {
            case EQ, IN -> {
                StringBuilder sb = new StringBuilder("(");
                boolean first = true;
                for (String value : cond.values) {
                    for (String col : cols) {
                        sb.append(first ? "" : " OR ").append(col).append(" = ").append(ph(value, params));
                        first = false;
                    }
                }
                return sb.append(")").toString();
            }
            case NE, NOT_IN -> { return "NOT (" + renderTextSearch(def, invert(cond), params) + ")"; }
            case CONTAINS -> {
                String value = cond.values.get(0);
                StringBuilder sb = new StringBuilder("(");
                for (int i = 0; i < cols.length; i++) {
                    if (i > 0) {
                        sb.append(" OR ");
                    }
                    sb.append(cols[i]).append(" LIKE CONCAT('%', ").append(ph(value, params)).append(", '%')");
                }
                return sb.append(")").toString();
            }
            case IS_EMPTY -> { return allColumnsEmpty(cols); }
            case IS_NOT_EMPTY -> { return anyColumnNotEmpty(cols); }
            default -> throw unsupported(def, cond);
        }
    }

    /** 名称→ID 引用字段：项目/类型/状态/经办人/报告人/组件/Epic/Sprint */
    private String renderIdRef(JqlFieldDef def, JqlAst.ConditionNode cond, List<Object> params) {
        switch (cond.op) {
            case EQ, IN -> { return def.column + " IN (" + refSubquery(def, cond.values, params) + ")"; }
            case NE, NOT_IN -> {
                String notIn = def.column + " NOT IN (" + refSubquery(def, cond.values, params) + ")";
                return def.nullable ? "(" + def.column + " IS NULL OR " + notIn + ")" : notIn;
            }
            case IS_EMPTY -> { return def.column + " IS NULL"; }
            case IS_NOT_EMPTY -> { return def.column + " IS NOT NULL"; }
            default -> throw unsupported(def, cond);
        }
    }

    /** 多值引用字段（标签、版本）：= / in 为包含任一值语义 */
    private String renderMultiRef(JqlFieldDef def, JqlAst.ConditionNode cond, List<Object> params) {
        switch (cond.op) {
            case EQ, IN -> { return multiRefExists(def, cond.values, params); }
            case NE, NOT_IN -> { return "NOT " + multiRefExists(def, cond.values, params); }
            case CONTAINS -> {
                String match = "r." + def.refNameColumns[0]
                        + " LIKE CONCAT('%', " + ph(cond.values.get(0), params) + ", '%')";
                return "EXISTS (SELECT 1 FROM " + def.refTable + " r WHERE r.del_flag = 0 AND " + match
                        + " AND CONCAT(',', " + def.listColumn + ", ',') LIKE CONCAT('%,', r."
                        + def.refIdColumn + ", ',%'))";
            }
            case IS_EMPTY -> { return "(" + def.listColumn + " IS NULL OR " + def.listColumn + " = '')"; }
            case IS_NOT_EMPTY -> { return "(" + def.listColumn + " IS NOT NULL AND " + def.listColumn + " != '')"; }
            default -> throw unsupported(def, cond);
        }
    }

    /** 日期时间字段：按天粒度比较 */
    private String renderDatetime(JqlFieldDef def, JqlAst.ConditionNode cond, List<Object> params) {
        String col = def.column;
        switch (cond.op) {
            case EQ -> { return dayBetween(col, cond.values.get(0), params); }
            case IN -> {
                StringJoiner joiner = new StringJoiner(" OR ");
                for (String value : cond.values) {
                    joiner.add(dayBetween(col, value, params));
                }
                return "(" + joiner + ")";
            }
            case NE, NOT_IN -> {
                StringJoiner joiner = new StringJoiner(" AND ");
                for (String value : cond.values) {
                    joiner.add("NOT " + dayBetween(col, value, params));
                }
                return "(" + joiner + ")";
            }
            case GT -> { return col + " > " + phDayEnd(requireDate(cond, cond.values.get(0)), params); }
            case GTE -> { return col + " >= " + phDayStart(requireDate(cond, cond.values.get(0)), params); }
            case LT -> { return col + " < " + phDayStart(requireDate(cond, cond.values.get(0)), params); }
            case LTE -> { return col + " <= " + phDayEnd(requireDate(cond, cond.values.get(0)), params); }
            case IS_EMPTY -> { return col + " IS NULL"; }
            case IS_NOT_EMPTY -> { return col + " IS NOT NULL"; }
            default -> throw unsupported(def, cond);
        }
    }

    /** 日期字段（截止日期） */
    private String renderDate(JqlFieldDef def, JqlAst.ConditionNode cond, List<Object> params) {
        String col = def.column;
        List<String> values = cond.values.stream().map(v -> requireDate(cond, v)).toList();
        switch (cond.op) {
            case EQ -> { return col + " = " + ph(values.get(0), params); }
            case NE -> { return "(" + col + " IS NULL OR " + col + " != " + ph(values.get(0), params) + ")"; }
            case IN -> { return col + " IN (" + phList(values, params) + ")"; }
            case NOT_IN -> { return "(" + col + " IS NULL OR " + col + " NOT IN (" + phList(values, params) + "))"; }
            case GT -> { return col + " > " + ph(values.get(0), params); }
            case GTE -> { return col + " >= " + ph(values.get(0), params); }
            case LT -> { return col + " < " + ph(values.get(0), params); }
            case LTE -> { return col + " <= " + ph(values.get(0), params); }
            case IS_EMPTY -> { return col + " IS NULL"; }
            case IS_NOT_EMPTY -> { return col + " IS NOT NULL"; }
            default -> throw unsupported(def, cond);
        }
    }

    // ==================== 自定义字段（design D7 行式 EAV） ====================

    private String renderCustom(JqlFieldDef def, JqlAst.ConditionNode cond, List<Object> params) {
        String fid = ph(def.customFieldId, params);
        String type = def.customType == null ? "" : def.customType;
        return switch (type) {
            case "TEXT" -> customTyped(cond, params, fid, "fv.val_text", false);
            case "NUMBER" -> customTyped(cond, params, fid, "fv.val_num", true);
            case "DATE" -> customTyped(cond, params, fid, "fv.val_date", false);
            case "USER" -> customUser(cond, params, fid);
            case "SELECT", "MULTI_SELECT" -> customOption(cond, params, fid);
            default -> throw new BusinessException(400, "JQL 字段错误：不支持的自定义字段类型「" + type + "」");
        };
    }

    /** TEXT/NUMBER/DATE 自定义字段：val_text / val_num / val_date 条件 */
    private String customTyped(JqlAst.ConditionNode cond, List<Object> params, String fid,
                               String valueColumn, boolean numeric) {
        List<Object> values = numeric
                ? cond.values.stream().map(v -> (Object) requireNumber(cond, v)).toList()
                : "fv.val_date".equals(valueColumn)
                        ? cond.values.stream().map(v -> (Object) requireDate(cond, v)).toList()
                        : cond.values.stream().map(v -> (Object) v).toList();
        switch (cond.op) {
            case EQ -> { return fvExists(fid, valueColumn + " = " + ph(values.get(0), params), params); }
            case NE -> { return "NOT " + fvExists(fid, valueColumn + " = " + ph(values.get(0), params), params); }
            case IN -> { return fvExists(fid, valueColumn + " IN (" + phList(values, params) + ")", params); }
            case NOT_IN -> { return "NOT " + fvExists(fid, valueColumn + " IN (" + phList(values, params) + ")", params); }
            case CONTAINS -> {
                if (numeric || "fv.val_date".equals(valueColumn)) {
                    throw unsupported(fieldOf(cond), cond);
                }
                return fvExists(fid,
                        valueColumn + " LIKE CONCAT('%', " + ph(values.get(0), params) + ", '%')", params);
            }            case GT -> { return fvExists(fid, valueColumn + " > " + ph(values.get(0), params), params); }
            case GTE -> { return fvExists(fid, valueColumn + " >= " + ph(values.get(0), params), params); }
            case LT -> { return fvExists(fid, valueColumn + " < " + ph(values.get(0), params), params); }
            case LTE -> { return fvExists(fid, valueColumn + " <= " + ph(values.get(0), params), params); }
            case IS_EMPTY -> {
                return "NOT " + fvExists(fid, valueColumn + " IS NOT NULL"
                        + ("fv.val_text".equals(valueColumn) ? " AND " + valueColumn + " != ''" : ""), params);
            }
            case IS_NOT_EMPTY -> {
                return fvExists(fid, valueColumn + " IS NOT NULL"
                        + ("fv.val_text".equals(valueColumn) ? " AND " + valueColumn + " != ''" : ""), params);
            }
            default -> throw unsupported(fieldOf(cond), cond);
        }
    }

    /** USER 自定义字段：按用户名/昵称解析为 val_user_id */
    private String customUser(JqlAst.ConditionNode cond, List<Object> params, String fid) {
        switch (cond.op) {
            case EQ, IN -> {
                return fvExists(fid, userMatchSubquery(cond.values, params), params);
            }
            case NE, NOT_IN -> {
                return "NOT " + fvExists(fid, userMatchSubquery(cond.values, params), params);
            }
            case IS_EMPTY -> { return "NOT " + fvExists(fid, "fv.val_user_id IS NOT NULL", params); }
            case IS_NOT_EMPTY -> { return fvExists(fid, "fv.val_user_id IS NOT NULL", params); }
            default -> throw unsupported(fieldOf(cond), cond);
        }
    }

    /** SELECT/MULTI_SELECT 自定义字段：选项值 → 选项ID 边界匹配（包含任一值语义） */
    private String customOption(JqlAst.ConditionNode cond, List<Object> params, String fid) {
        switch (cond.op) {
            case EQ, IN -> { return fvExists(fid, optionMatchSubquery(fid, cond.values, params), params); }
            case NE, NOT_IN -> {
                return "NOT " + fvExists(fid, optionMatchSubquery(fid, cond.values, params), params);
            }
            case IS_EMPTY -> {
                return "NOT " + fvExists(fid, "fv.val_option_ids IS NOT NULL AND fv.val_option_ids != ''", params);
            }
            case IS_NOT_EMPTY -> {
                return fvExists(fid, "fv.val_option_ids IS NOT NULL AND fv.val_option_ids != ''", params);
            }
            default -> throw unsupported(fieldOf(cond), cond);
        }
    }

    // ==================== 模板辅助 ====================

    /** 添加参数并返回占位符 */
    private String ph(Object value, List<Object> params) {
        params.add(value);
        return "#{jqlParams[" + (params.size() - 1) + "]}";
    }

    /** 多值参数占位符列表 */
    private String phList(List<?> values, List<Object> params) {
        StringJoiner joiner = new StringJoiner(", ");
        for (Object value : values) {
            joiner.add(ph(value, params));
        }
        return joiner.toString();
    }

    /** 引用表解析子查询：名称列（1..N，每列同组参数）匹配 */
    private String refSubquery(JqlFieldDef def, List<String> values, List<Object> params) {
        StringBuilder sb = new StringBuilder("SELECT ").append(def.refIdColumn)
                .append(" FROM ").append(def.refTable)
                .append(" WHERE del_flag = 0 AND (");
        for (int i = 0; i < def.refNameColumns.length; i++) {
            if (i > 0) {
                sb.append(" OR ");
            }
            sb.append(def.refNameColumns[i]).append(" IN (");
            for (int j = 0; j < values.size(); j++) {
                if (j > 0) {
                    sb.append(", ");
                }
                sb.append(ph(values.get(j), params));
            }
            sb.append(")");
        }
        return sb.append(")").toString();
    }

    /** 多值引用存在性子查询（含任一值） */
    private String multiRefExists(JqlFieldDef def, List<String> values, List<Object> params) {
        return "EXISTS (SELECT 1 FROM " + def.refTable + " r WHERE r.del_flag = 0 AND r."
                + def.refNameColumns[0] + " IN (" + phList(values, params)
                + ") AND CONCAT(',', " + def.listColumn + ", ',') LIKE CONCAT('%,', r."
                + def.refIdColumn + ", ',%'))";
    }

    /** 某天 0 点 ~ 24 点区间（两处独立参数） */
    private String dayBetween(String col, String rawValue, List<Object> params) {
        String day = requireDate(null, rawValue);
        return "(" + col + " >= CONCAT(" + ph(day, params) + ", ' 00:00:00')"
                + " AND " + col + " <= CONCAT(" + ph(day, params) + ", ' 23:59:59'))";
    }

    private String phDayStart(String day, List<Object> params) {
        return "CONCAT(" + ph(day, params) + ", ' 00:00:00')";
    }

    private String phDayEnd(String day, List<Object> params) {
        return "CONCAT(" + ph(day, params) + ", ' 23:59:59')";
    }

    /** 自定义字段值存在性子查询模板 */
    private String fvExists(String fidPlaceholder, String innerCondition, List<Object> params) {
        return "EXISTS (SELECT 1 FROM jira_field_value fv WHERE fv.issue_id = j.issue_id"
                + " AND fv.field_id = " + fidPlaceholder + " AND fv.del_flag = 0"
                + " AND " + innerCondition + ")";
    }

    /** sys_user 用户名/昵称解析子查询 */
    private String userMatchSubquery(List<String> values, List<Object> params) {
        StringBuilder sb = new StringBuilder("fv.val_user_id IN (SELECT user_id FROM sys_user"
                + " WHERE del_flag = 0 AND (");
        for (int i = 0; i < 2; i++) {
            if (i > 0) {
                sb.append(" OR ");
            }
            sb.append(i == 0 ? "username" : "nickname").append(" IN (");
            for (int j = 0; j < values.size(); j++) {
                if (j > 0) {
                    sb.append(", ");
                }
                sb.append(ph(values.get(j), params));
            }
            sb.append(")");
        }
        return sb.append("))").toString();
    }

    /** 选项值匹配子查询：选项值 → 选项ID，再对 val_option_ids 做边界匹配 */
    private String optionMatchSubquery(String fidPlaceholder, List<String> values, List<Object> params) {
        return "EXISTS (SELECT 1 FROM jira_field_option o WHERE o.field_id = " + fidPlaceholder
                + " AND o.del_flag = 0 AND o.value IN (" + phList(values, params)
                + ") AND CONCAT(',', fv.val_option_ids, ',') LIKE CONCAT('%,', o.option_id, ',%'))";
    }

    private String allColumnsEmpty(String[] cols) {
        StringJoiner joiner = new StringJoiner(" AND ");
        for (String col : cols) {
            joiner.add("(" + col + " IS NULL OR " + col + " = '')");
        }
        return "(" + joiner + ")";
    }

    private String anyColumnNotEmpty(String[] cols) {
        StringJoiner joiner = new StringJoiner(" OR ");
        for (String col : cols) {
            joiner.add("(" + col + " IS NOT NULL AND " + col + " != '')");
        }
        return "(" + joiner + ")";
    }

    // ==================== 排序 ====================

    private String renderOrderBy(List<JqlAst.JqlOrderBy> items) {
        if (items == null || items.isEmpty()) {
            return null;
        }
        StringJoiner joiner = new StringJoiner(", ");
        for (JqlAst.JqlOrderBy item : items) {
            String column = schema.resolveOrderColumn(item.field);
            if (column == null) {
                JqlFieldDef def = schema.resolveQueryField(item.field);
                if (def != null && def.kind == JqlFieldDef.Kind.CUSTOM) {
                    throw new BusinessException(400, "JQL 排序错误：暂不支持按自定义字段「"
                            + item.field + "」排序（位置 " + (item.fieldPos + 1) + "）");
                }
                throw new BusinessException(400, "JQL 排序错误：「" + item.field
                        + "」不是可排序字段（位置 " + (item.fieldPos + 1) + "）");
            }
            joiner.add(column + (item.asc ? " ASC" : " DESC"));
        }
        return joiner.toString();
    }

    // ==================== 值归一化与校验 ====================

    private String normalizeValue(JqlFieldDef def, String value) {
        String v = value == null ? "" : value.trim();
        return def.upperValue ? v.toUpperCase(Locale.ROOT) : v;
    }

    private List<String> normalizeValues(JqlFieldDef def, List<String> values) {
        return values.stream().map(v -> normalizeValue(def, v)).toList();
    }

    /** 日期校验（yyyy-MM-dd），非法抛 400 */
    private String requireDate(JqlAst.ConditionNode cond, String value) {
        String v = value == null ? "" : value.trim();
        try {
            LocalDate.parse(v);
            return v;
        } catch (DateTimeParseException e) {
            String field = cond == null ? "该字段" : cond.field;
            throw new BusinessException(400, "JQL 值错误：「" + field + "」的日期值「"
                    + value + "」必须为 yyyy-MM-dd 格式");
        }
    }

    /** 数字校验，非法抛 400 */
    private BigDecimal requireNumber(JqlAst.ConditionNode cond, String value) {
        String v = value == null ? "" : value.trim();
        try {
            return new BigDecimal(v);
        } catch (NumberFormatException e) {
            throw new BusinessException(400, "JQL 值错误：「" + cond.field + "」的取值「"
                    + value + "」必须为数字");
        }
    }

    /** NOT/NOT_IN 复用 EQ/IN 渲染 */
    private JqlAst.ConditionNode invert(JqlAst.ConditionNode cond) {
        JqlOperator inverted = cond.op == JqlOperator.NE ? JqlOperator.EQ : JqlOperator.IN;
        return new JqlAst.ConditionNode(cond.field, cond.fieldPos, inverted, cond.values);
    }

    private JqlFieldDef fieldOf(JqlAst.ConditionNode cond) {
        return schema.resolveQueryField(cond.field);
    }

    private BusinessException unsupported(JqlFieldDef def, JqlAst.ConditionNode cond) {
        return new BusinessException(400, "JQL 字段错误：「" + cond.field
                + "」不支持运算符「" + cond.op.getSymbol() + "」");
    }
}
