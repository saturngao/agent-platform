package com.aip.platform.jira.jql;

import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.entity.JiraField;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JQL 白名单翻译器单元测试（任务 4.2）
 *
 * <p>重点验证防注入（design D6 / spec「JQL 语法校验」）：注入样例值
 * （引号/分号/OR 1=1/注释符）只作为预编译参数出现，SQL 片段中仅含
 * 白名单列名与 #{jqlParams[N]} 占位符。</p>
 */
class JqlTranslatorTest {

    /** 内置字段 + 启用中自定义字段（severity=单选 / regress_count=数字 / qa_owner=人员） */
    private final JqlSchema schema = new JqlSchema(List.of(
            customField(11L, "severity", "SELECT"),
            customField(12L, "regress_count", "NUMBER"),
            customField(13L, "qa_owner", "USER"),
            customField(14L, "blocked_reason", "TEXT")));

    private final JqlTranslator translator = new JqlTranslator(schema);

    /** 与 JqlSchema.PRIORITY_ORDER 一致（优先级按业务序而非字典序排序） */
    private static final String PRIORITY_ORDER =
            "CASE j.priority WHEN 'HIGHEST' THEN 5 WHEN 'HIGH' THEN 4 WHEN 'MEDIUM' THEN 3"
                    + " WHEN 'LOW' THEN 2 WHEN 'LOWEST' THEN 1 ELSE 0 END";

    private static JiraField customField(Long id, String key, String type) {
        JiraField field = new JiraField();
        field.setFieldId(id);
        field.setFieldKey(key);
        field.setFieldType(type);
        field.setEnabled(1);
        return field;
    }

    private JqlCondition translate(String jql) {
        return translator.translate(JqlParser.parse(jql));
    }

    // ==================== spec 场景 ====================

    @Test
    void unknownFieldRejected() {
        BusinessException ex = assertThrows(BusinessException.class, () -> translate("foo = 1"));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("「foo」不是可查询字段"), ex.getMessage());
        assertTrue(ex.getMessage().contains("位置"), ex.getMessage());
    }

    @Test
    void combinedQueryWithOrderBy() {
        JqlCondition cond = translate(
                "project = NRM AND status in (待办, 进行中) ORDER BY priority DESC");
        // project 键/名双列匹配（两个参数）；status 单列
        assertEquals("(j.project_id IN (SELECT project_id FROM jira_project WHERE del_flag = 0"
                + " AND (project_key IN (#{jqlParams[0]}) OR name IN (#{jqlParams[1]})))"
                + " AND j.status_id IN (SELECT status_id FROM jira_status WHERE del_flag = 0"
                + " AND (name IN (#{jqlParams[2]}, #{jqlParams[3]}))))",
                cond.getWhereSql());
        assertEquals(List.of("NRM", "NRM", "待办", "进行中"), cond.getParams());
        assertEquals(PRIORITY_ORDER + " DESC", cond.getOrderBySql());
    }

    @Test
    void labelContainsAnyValueSemantics() {
        JqlCondition cond = translate("标签 = 后端");
        assertEquals("EXISTS (SELECT 1 FROM jira_label r WHERE r.del_flag = 0"
                        + " AND r.name IN (#{jqlParams[0]})"
                        + " AND CONCAT(',', j.label_ids, ',') LIKE CONCAT('%,', r.label_id, ',%'))",
                cond.getWhereSql());
        assertEquals(List.of("后端"), cond.getParams());
    }

    @Test
    void customSelectFieldTranslatesToExistsSubquery() {
        JqlCondition cond = translate("severity = 致命");
        assertEquals("EXISTS (SELECT 1 FROM jira_field_value fv WHERE fv.issue_id = j.issue_id"
                + " AND fv.field_id = #{jqlParams[0]} AND fv.del_flag = 0"
                + " AND EXISTS (SELECT 1 FROM jira_field_option o WHERE o.field_id = #{jqlParams[0]}"
                + " AND o.del_flag = 0 AND o.value IN (#{jqlParams[1]})"
                + " AND CONCAT(',', fv.val_option_ids, ',') LIKE CONCAT('%,', o.option_id, ',%')))",
                cond.getWhereSql());
        assertEquals(List.of(11L, "致命"), cond.getParams());
    }

    @Test
    void customNumberFieldValidatesNumericValue() {
        JqlCondition cond = translate("regress_count > 3");
        assertTrue(cond.getWhereSql().contains("fv.val_num > #{jqlParams[1]}"));
        assertEquals(new BigDecimal("3"), cond.getParams().get(1));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> translate("regress_count > abc"));
        assertTrue(ex.getMessage().contains("必须为数字"), ex.getMessage());
    }

    @Test
    void customUserFieldResolvesByUsernameOrNickname() {
        JqlCondition cond = translate("qa_owner = zhangwei");
        assertTrue(cond.getWhereSql().contains(
                "fv.val_user_id IN (SELECT user_id FROM sys_user WHERE del_flag = 0"));
        assertTrue(cond.getWhereSql().contains("username IN (#{jqlParams[1]})"));
        assertTrue(cond.getWhereSql().contains("nickname IN (#{jqlParams[2]})"));
        assertEquals(List.of(13L, "zhangwei", "zhangwei"), cond.getParams());
    }

    @Test
    void isEmptySemantics() {
        JqlCondition assignee = translate("assignee is empty");
        assertEquals("j.assignee_id IS NULL", assignee.getWhereSql());

        JqlCondition label = translate("标签 is empty");
        assertEquals("(j.label_ids IS NULL OR j.label_ids = '')", label.getWhereSql());

        JqlCondition custom = translate("blocked_reason is not empty");
        assertTrue(custom.getWhereSql().startsWith("EXISTS (SELECT 1 FROM jira_field_value fv"));
        assertTrue(custom.getWhereSql().contains("fv.val_text IS NOT NULL AND fv.val_text != ''"));
    }

    @Test
    void datetimeDayGranularityComparison() {
        JqlCondition cond = translate("created > 2026-01-01");
        assertEquals("j.create_time > CONCAT(#{jqlParams[0]}, ' 23:59:59')", cond.getWhereSql());
        assertEquals(List.of("2026-01-01"), cond.getParams());

        assertThrows(BusinessException.class, () -> translate("created > 20260101"));
    }

    @Test
    void unsupportedOperatorRejected() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> translate("issue > NRM-1"));
        assertTrue(ex.getMessage().contains("不支持运算符"), ex.getMessage());
    }

    @Test
    void orderByWhitelist() {
        assertEquals(PRIORITY_ORDER + " DESC, j.create_time ASC",
                translate("priority = HIGH ORDER BY priority DESC, created ASC").getOrderBySql());

        BusinessException unknown = assertThrows(BusinessException.class,
                () -> translate("status = 待办 ORDER BY foo"));
        assertTrue(unknown.getMessage().contains("「foo」不是可排序字段"), unknown.getMessage());

        BusinessException custom = assertThrows(BusinessException.class,
                () -> translate("status = 待办 ORDER BY severity"));
        assertTrue(custom.getMessage().contains("暂不支持按自定义字段"), custom.getMessage());
    }

    @Test
    void blankJqlHasNoCondition() {
        JqlCondition cond = translate("  ");
        assertNull(cond.getWhereSql());
        assertTrue(cond.getParams().isEmpty());
        assertNull(cond.getOrderBySql());
    }

    // ==================== 注入样例（design D6） ====================

    /** 占位符索引必须覆盖 0..n-1 且参数数量一致（值只进参数，可重复引用同一占位符） */
    private static void assertParameterized(JqlCondition cond) {
        java.util.Set<Integer> indices = new java.util.TreeSet<>();
        java.util.regex.Matcher matcher =
                Pattern.compile("#\\{jqlParams\\[(\\d+)\\]}").matcher(cond.getWhereSql());
        while (matcher.find()) {
            indices.add(Integer.parseInt(matcher.group(1)));
        }
        assertEquals(cond.getParams().size(), indices.size(),
                "去重后的占位符数量必须与参数数量一致");
        for (int i = 0; i < cond.getParams().size(); i++) {
            assertTrue(indices.contains(i), "缺少占位符 #{jqlParams[" + i + "]}");
        }
    }

    private static void assertNoInjectionLeak(JqlCondition cond, String payload) {
        String sql = cond.getWhereSql() == null ? "" : cond.getWhereSql();
        // SQL 文本中不得出现注入 payload 的特征片段（短于 4 的片段多为通用关键字，跳过）
        for (String fragment : payload.split("[\\s';()=]+")) {
            if (fragment.length() >= 4) {
                assertTrue(!sql.contains(fragment),
                        "SQL 片段不得包含用户输入片段：" + fragment);
            }
        }
        assertTrue(!sql.contains(" OR 1=1") && !sql.contains("--"),
                "SQL 片段不得包含注入运算符");
    }

    @Test
    void quoteInjectionStaysInParameter() {
        String payload = "zhangwei' OR '1'='1";
        JqlCondition cond = translate("assignee = \"" + payload + "\"");
        assertEquals(2, cond.getParams().size());
        assertEquals(payload, cond.getParams().get(0));
        assertEquals(payload, cond.getParams().get(1));
        assertParameterized(cond);
        assertNoInjectionLeak(cond, payload);
    }

    @Test
    void orOneEqualsOneInjectionStaysInParameter() {
        // 值内嵌双引号：JQL 用反斜杠转义，值 = NRM" OR 1=1 --
        String payload = "NRM\" OR 1=1 --";
        JqlCondition cond = translate("project = \"NRM\\\" OR 1=1 --\"");
        assertEquals(payload, cond.getParams().get(0));
        assertParameterized(cond);
        assertNoInjectionLeak(cond, payload);
    }

    @Test
    void semicolonDropTableInjectionStaysInParameter() {
        String payload = "x'); DROP TABLE jira_issue; --";
        JqlCondition cond = translate("text ~ \"" + payload + "\"");
        // text = 标题+描述 双列搜索，值按列各占一个参数
        assertEquals(List.of(payload, payload), cond.getParams());
        assertParameterized(cond);
        assertNoInjectionLeak(cond, payload);
        // 值参与的是 LIKE 参数化匹配，不会结束字符串
        assertTrue(cond.getWhereSql().contains(
                "j.description LIKE CONCAT('%', #{jqlParams[1]}, '%')"));
    }

    @Test
    void inListInjectionStaysInParameter() {
        String payload = "待办') OR ('1'='1";
        JqlCondition cond = translate("status in (待办, \"" + payload + "\")");
        assertEquals(List.of("待办", payload), cond.getParams());
        assertParameterized(cond);
        assertNoInjectionLeak(cond, payload);
    }

    @Test
    void orderByCannotInjectSqlText() {
        // 排序字段必须命中白名单；任何尝试注入的“字段名”都会被拒绝
        BusinessException ex = assertThrows(BusinessException.class,
                () -> translate("status = 待办 ORDER BY issue_no; DROP TABLE jira_issue"));
        assertTrue(ex.getMessage().contains("不是可排序字段") || ex.getMessage().contains("JQL 语法错误"),
                ex.getMessage());
    }
}
