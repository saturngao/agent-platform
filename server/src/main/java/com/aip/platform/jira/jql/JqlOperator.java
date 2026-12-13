package com.aip.platform.jira.jql;

/**
 * JQL 条件运算符
 */
public enum JqlOperator {

    /** 等于 */
    EQ("="),
    /** 不等于 */
    NE("!="),
    /** 大于 */
    GT(">"),
    /** 大于等于 */
    GTE(">="),
    /** 小于 */
    LT("<"),
    /** 小于等于 */
    LTE("<="),
    /** 属于任一值 */
    IN("in"),
    /** 不属于任一值 */
    NOT_IN("not in"),
    /** 包含（模糊匹配文本） */
    CONTAINS("~"),
    /** 字段为空（null 或空串） */
    IS_EMPTY("is empty"),
    /** 字段非空 */
    IS_NOT_EMPTY("is not empty");

    private final String symbol;

    JqlOperator(String symbol) {
        this.symbol = symbol;
    }

    public String getSymbol() {
        return symbol;
    }
}
