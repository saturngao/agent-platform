package com.aip.platform.jira.workflow;

import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.automation.JiraConditionExpr;
import com.aip.platform.jira.entity.JiraIssue;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 条件表达式解析与求值单元测试（spec workflow-automation 审计安全约束）
 *
 * <p>覆盖：合法表达式、各拒绝路径（含注入样例 OR 1=1 / assignee = '' OR 1=1）、求值语义。</p>
 */
class JiraConditionExprTest {

    // ==================== 合法解析 ====================

    @Test
    void parsesSimpleEquality() {
        JiraConditionExpr.Node node = JiraConditionExpr.parse("priority = HIGH");
        assertTrue(node instanceof JiraConditionExpr.Comparison c && "priority".equals(c.field()));
    }

    @Test
    void parsesQuotedValueWithAnd() {
        assertDoesNotThrow(() -> JiraConditionExpr.parse(
                "priority = HIGH and assignee = '张伟'"));
    }

    @Test
    void parsesNotEqualsAndIsEmpty() {
        assertDoesNotThrow(() -> JiraConditionExpr.parse("priority != LOW"));
        assertDoesNotThrow(() -> JiraConditionExpr.parse("assignee IS EMPTY"));
        assertDoesNotThrow(() -> JiraConditionExpr.parse("reporter is not empty"));
    }

    @Test
    void parsesMultipleAndConditions() {
        assertDoesNotThrow(() -> JiraConditionExpr.parse(
                "priority = HIGH and assignee IS NOT EMPTY and status = 待办"));
    }

    // ==================== 注入与非法样例（spec：条件表达式注入被拒） ====================

    @Test
    void rejectsSqlInjectionOrOneEqualsOne() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> JiraConditionExpr.parse("assignee = '' OR 1=1"));
        assertTrue(e.getMessage().contains("条件表达式不合法"));
    }

    @Test
    void rejectsOrKeyword() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> JiraConditionExpr.parse("priority = HIGH OR status = 待办"));
        assertTrue(e.getMessage().contains("条件表达式不合法"));
    }

    @Test
    void rejectsEmptyStringLiteral() {
        assertThrows(BusinessException.class, () -> JiraConditionExpr.parse("assignee = ''"));
    }

    @Test
    void rejectsUnknownField() {
        assertThrows(BusinessException.class, () -> JiraConditionExpr.parse("password = 'x'"));
    }

    @Test
    void rejectsSqlCommentAndSemicolon() {
        assertThrows(BusinessException.class,
                () -> JiraConditionExpr.parse("priority = HIGH -- drop table jira_issue"));
        assertThrows(BusinessException.class,
                () -> JiraConditionExpr.parse("priority = HIGH;"));
    }

    @Test
    void rejectsParentheses() {
        assertThrows(BusinessException.class,
                () -> JiraConditionExpr.parse("(priority = HIGH)"));
    }

    @Test
    void rejectsDanglingOperator() {
        assertThrows(BusinessException.class, () -> JiraConditionExpr.parse("priority ="));
        assertThrows(BusinessException.class, () -> JiraConditionExpr.parse("priority"));
    }

    @Test
    void rejectsGreaterThanOperators() {
        assertThrows(BusinessException.class, () -> JiraConditionExpr.parse("priority > HIGH"));
    }

    // ==================== 求值语义 ====================

    @Test
    void evaluatesEqualsCaseInsensitively() {
        Map<String, String> values = new HashMap<>();
        values.put("priority", "HIGH");
        assertTrue(JiraConditionExpr.evaluate(JiraConditionExpr.parse("priority = high"), values));
        assertFalse(JiraConditionExpr.evaluate(JiraConditionExpr.parse("priority = LOW"), values));
    }

    @Test
    void evaluatesNotEquals() {
        Map<String, String> values = new HashMap<>();
        values.put("priority", "HIGH");
        assertTrue(JiraConditionExpr.evaluate(JiraConditionExpr.parse("priority != LOW"), values));
        assertFalse(JiraConditionExpr.evaluate(JiraConditionExpr.parse("priority != HIGH"), values));
    }

    @Test
    void evaluatesEmptyChecks() {
        Map<String, String> values = new HashMap<>();
        values.put("assignee", null);
        assertTrue(JiraConditionExpr.evaluate(JiraConditionExpr.parse("assignee IS EMPTY"), values));
        assertFalse(JiraConditionExpr.evaluate(JiraConditionExpr.parse("assignee IS NOT EMPTY"), values));
    }

    @Test
    void evaluatesConjunction() {
        Map<String, String> values = new HashMap<>();
        values.put("priority", "HIGH");
        values.put("assignee", "张伟");
        assertTrue(JiraConditionExpr.evaluate(
                JiraConditionExpr.parse("priority = HIGH and assignee = 张伟"), values));
        assertFalse(JiraConditionExpr.evaluate(
                JiraConditionExpr.parse("priority = HIGH and assignee = 李四"), values));
    }

    @Test
    void comparisonAgainstNullActualIsFalse() {
        Map<String, String> values = new HashMap<>();
        values.put("assignee", null);
        assertFalse(JiraConditionExpr.evaluate(JiraConditionExpr.parse("assignee = 张伟"), values));
    }

    @Test
    void issueValuesExtraction() {
        JiraIssue issue = new JiraIssue();
        issue.setPriority("HIGH");
        issue.setAssigneeName("张伟");
        issue.setStatusName("待办");
        issue.setTypeName("故事");
        Map<String, String> values = JiraConditionExpr.issueValues(issue);
        assertEquals("HIGH", values.get("priority"));
        assertEquals("张伟", values.get("assignee"));
        assertEquals("待办", values.get("status"));
        assertTrue(JiraConditionExpr.evaluate(
                JiraConditionExpr.parse("priority = HIGH and assignee = 张伟"), issue));
    }
}
