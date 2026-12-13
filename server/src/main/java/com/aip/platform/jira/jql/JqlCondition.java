package com.aip.platform.jira.jql;

/**
 * JQL 翻译产物：受控 SQL 条件片段 + 参数值列表 + 排序片段
 *
 * <p>{@link #whereSql} 只包含代码内固定的列名/子查询模板与
 * {@code #{jqlParams[N]}} 参数占位符；用户输入全部进入 {@link #params}，
 * 由 JDBC 预编译参数化（design D6：用户输入永不拼接进 SQL 文本）。</p>
 */
public final class JqlCondition {

    /** WHERE 片段（不含前导 AND）；null 表示无条件 */
    private final String whereSql;
    /** 预编译参数（与 whereSql 中的 #{jqlParams[N]} 一一对应） */
    private final java.util.List<Object> params;
    /** ORDER BY 片段（不含 ORDER BY 关键字）；null 表示默认排序 */
    private final String orderBySql;

    public JqlCondition(String whereSql, java.util.List<Object> params, String orderBySql) {
        this.whereSql = whereSql == null || whereSql.isBlank() ? null : whereSql;
        this.params = java.util.List.copyOf(params);
        this.orderBySql = orderBySql == null || orderBySql.isBlank() ? null : orderBySql;
    }

    public String getWhereSql() {
        return whereSql;
    }

    public java.util.List<Object> getParams() {
        return params;
    }

    public String getOrderBySql() {
        return orderBySql;
    }
}
