package com.aip.platform.jira.jql;

import com.aip.platform.common.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JQL 词法/语法解析器单元测试（任务 4.1）
 *
 * <p>覆盖 spec 场景：组合查询（AND/OR/NOT/括号）、括号不闭合、引号不匹配、
 * 运算符缺失、in / not in / is (not) empty、ORDER BY、空白 JQL。</p>
 */
class JqlParserTest {

    private static JqlAst.ConditionNode condition(JqlAst ast) {
        return (JqlAst.ConditionNode) ast;
    }

    @Test
    void combinedQueryWithOrderBy() {
        JqlAst.JqlQuery query = JqlParser.parse(
                "project = NRM AND status in (待办, 进行中) ORDER BY priority DESC");
        JqlAst.AndNode and = (JqlAst.AndNode) query.where;
        JqlAst.ConditionNode project = condition(and.left);
        assertEquals("project", project.field);
        assertEquals(JqlOperator.EQ, project.op);
        assertEquals(List.of("NRM"), project.values);

        JqlAst.ConditionNode status = condition(and.right);
        assertEquals("status", status.field);
        assertEquals(JqlOperator.IN, status.op);
        assertEquals(List.of("待办", "进行中"), status.values);

        assertEquals(1, query.orderBy.size());
        assertEquals("priority", query.orderBy.get(0).field);
        assertTrue(!query.orderBy.get(0).asc);
    }

    @Test
    void orNotAndParentheses() {
        JqlAst.JqlQuery query = JqlParser.parse(
                "NOT (assignee = zhangwei OR assignee = lisi) AND priority = HIGH");
        JqlAst.AndNode and = (JqlAst.AndNode) query.where;
        JqlAst.NotNode not = (JqlAst.NotNode) and.left;
        JqlAst.OrNode or = (JqlAst.OrNode) not.expr;
        assertEquals("zhangwei", condition(or.left).values.get(0));
        assertEquals("lisi", condition(or.right).values.get(0));
        assertEquals(JqlOperator.EQ, condition(and.right).op);
    }

    @Test
    void containsOperatorOnText() {
        JqlAst.ConditionNode cond = condition(JqlParser.parse("text ~ \"xxx\"").where);
        assertEquals("text", cond.field);
        assertEquals(JqlOperator.CONTAINS, cond.op);
        assertEquals(List.of("xxx"), cond.values);
    }

    @Test
    void chineseFieldAndValueAliases() {
        JqlAst.ConditionNode cond = condition(JqlParser.parse("标签 = 后端").where);
        assertEquals("标签", cond.field);
        assertEquals(List.of("后端"), cond.values);
    }

    @Test
    void notInAndComparisonOperators() {
        JqlAst.ConditionNode notIn = condition(
                JqlParser.parse("type not in (缺陷, 任务)").where);
        assertEquals(JqlOperator.NOT_IN, notIn.op);
        assertEquals(List.of("缺陷", "任务"), notIn.values);

        assertEquals(JqlOperator.GTE, condition(JqlParser.parse("estimate >= 3.5").where).op);
        assertEquals(JqlOperator.LT, condition(JqlParser.parse("due < 2026-01-01").where).op);
        assertEquals(JqlOperator.NE, condition(JqlParser.parse("priority != HIGH").where).op);
    }

    @Test
    void isEmptyVariants() {
        JqlAst.ConditionNode empty = condition(JqlParser.parse("assignee is empty").where);
        assertEquals(JqlOperator.IS_EMPTY, empty.op);
        assertTrue(empty.values.isEmpty());

        JqlAst.ConditionNode notEmpty = condition(
                JqlParser.parse("assignee IS NOT EMPTY").where);
        assertEquals(JqlOperator.IS_NOT_EMPTY, notEmpty.op);
    }

    @Test
    void multipleOrderByItems() {
        JqlAst.JqlQuery query = JqlParser.parse(
                "status = 待办 ORDER BY priority DESC, created ASC");
        assertEquals(2, query.orderBy.size());
        assertTrue(!query.orderBy.get(0).asc);
        assertTrue(query.orderBy.get(1).asc);
    }

    @Test
    void unclosedParenthesisRejected() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> JqlParser.parse("project = NRM AND (status = 待办"));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("JQL 语法错误：括号不匹配"), ex.getMessage());
    }

    @Test
    void strayCloseParenthesisRejected() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> JqlParser.parse("status = 待办)"));
        assertTrue(ex.getMessage().contains("括号不匹配"), ex.getMessage());
    }

    @Test
    void unclosedQuoteRejected() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> JqlParser.parse("text ~ \"abc"));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("引号不匹配"), ex.getMessage());
        assertTrue(ex.getMessage().contains("位置"), ex.getMessage());
    }

    @Test
    void missingOperatorRejected() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> JqlParser.parse("project NRM"));
        assertTrue(ex.getMessage().contains("缺少运算符"), ex.getMessage());
    }

    @Test
    void missingValueRejected() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> JqlParser.parse("project ="));
        assertTrue(ex.getMessage().contains("缺少条件值"), ex.getMessage());
    }

    @Test
    void trailingGarbageRejected() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> JqlParser.parse("status = 待办 foo"));
        assertTrue(ex.getMessage().contains("意外的「foo」"), ex.getMessage());
    }

    @Test
    void emptyListAfterInRejected() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> JqlParser.parse("status in ()"));
        assertTrue(ex.getMessage().contains("列表"), ex.getMessage());
    }

    @Test
    void blankJqlMeansMatchAll() {
        assertNull(JqlParser.parse("  ").where);
        assertNull(JqlParser.parse(null).where);
        assertTrue(JqlParser.parse("").orderBy.isEmpty());
    }

    @Test
    void orderOnlyQueryWithoutCondition() {
        JqlAst.JqlQuery query = JqlParser.parse("ORDER BY priority DESC");
        assertNull(query.where);
        assertEquals("priority", query.orderBy.get(0).field);
    }

    @Test
    void issueNoValueLexedAsSingleWord() {
        JqlAst.ConditionNode cond = condition(JqlParser.parse("issue = NRM-12").where);
        assertEquals(List.of("NRM-12"), cond.values);
    }

    @Test
    void quotedStringKeepsSpecialCharacters() {
        JqlAst.ConditionNode cond = condition(
                JqlParser.parse("text ~ \"a, b (c) = 'd'\"").where);
        assertEquals("a, b (c) = 'd'", cond.values.get(0));
    }

    @Test
    void lexerRejectsIllegalCharacter() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> JqlParser.parse("status = @#$"));
        assertTrue(ex.getMessage().contains("非法字符"), ex.getMessage());
    }
}
