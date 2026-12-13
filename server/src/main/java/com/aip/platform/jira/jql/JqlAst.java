package com.aip.platform.jira.jql;

import java.util.List;

/**
 * JQL 抽象语法树（design D6：手写递归下降 parser 的产物）
 *
 * <p>节点均为不可变对象；值统一保留词法层原始文本，类型化转换（数字/日期）
 * 由 {@link JqlTranslator} 按字段类型完成。</p>
 */
public abstract class JqlAst {

    private JqlAst() {
    }

    /** 完整查询：可选 WHERE 表达式 + 可选 ORDER BY 列表 */
    public static final class JqlQuery extends JqlAst {

        /** 条件表达式；null 表示无条件（匹配全部） */
        public final JqlAst where;
        /** 排序项；空列表表示使用默认排序 */
        public final List<JqlOrderBy> orderBy;

        public JqlQuery(JqlAst where, List<JqlOrderBy> orderBy) {
            this.where = where;
            this.orderBy = orderBy == null ? List.of() : List.copyOf(orderBy);
        }
    }

    /** 单个排序项 */
    public static final class JqlOrderBy {

        public final String field;
        public final boolean asc;
        /** 字段名位置（错误定位用） */
        public final int fieldPos;

        public JqlOrderBy(String field, boolean asc, int fieldPos) {
            this.field = field;
            this.asc = asc;
            this.fieldPos = fieldPos;
        }
    }

    /** AND 组合 */
    public static final class AndNode extends JqlAst {

        public final JqlAst left;
        public final JqlAst right;

        public AndNode(JqlAst left, JqlAst right) {
            this.left = left;
            this.right = right;
        }
    }

    /** OR 组合 */
    public static final class OrNode extends JqlAst {

        public final JqlAst left;
        public final JqlAst right;

        public OrNode(JqlAst left, JqlAst right) {
            this.left = left;
            this.right = right;
        }
    }

    /** NOT 取反 */
    public static final class NotNode extends JqlAst {

        public final JqlAst expr;

        public NotNode(JqlAst expr) {
            this.expr = expr;
        }
    }

    /** 字段条件：field op values（IS_EMPTY / IS_NOT_EMPTY 时 values 为空列表） */
    public static final class ConditionNode extends JqlAst {

        public final String field;
        /** 字段名位置（0 基，错误定位用） */
        public final int fieldPos;
        public final JqlOperator op;
        public final List<String> values;

        public ConditionNode(String field, int fieldPos, JqlOperator op, List<String> values) {
            this.field = field;
            this.fieldPos = fieldPos;
            this.op = op;
            this.values = values == null ? List.of() : List.copyOf(values);
        }
    }
}
