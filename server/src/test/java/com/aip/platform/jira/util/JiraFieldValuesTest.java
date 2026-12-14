package com.aip.platform.jira.util;

import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraField;
import com.aip.platform.jira.entity.JiraFieldOption;
import com.aip.platform.jira.entity.JiraFieldValue;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 自定义字段值纯逻辑单元测试（任务 3.4：值类型校验/必填拒绝/默认值应用）
 */
class JiraFieldValuesTest {

    private static JiraField field(String key, String name, String type) {
        JiraField field = new JiraField();
        field.setFieldId(100L);
        field.setFieldKey(key);
        field.setName(name);
        field.setFieldType(type);
        field.setEnabled(1);
        return field;
    }

    private static JiraFieldOption option(long id, String value) {
        JiraFieldOption option = new JiraFieldOption();
        option.setOptionId(id);
        option.setFieldId(100L);
        option.setValue(value);
        option.setSort(0);
        return option;
    }

    // ==================== 值类型校验 ====================

    @Test
    void numberFieldRejectsNonNumeric() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> JiraFieldValues.normalize(field("regress", "回归次数", JiraConstants.FIELD_NUMBER),
                        "两次", null));
        assertEquals("回归次数必须为数字", ex.getMessage());
    }

    @Test
    void dateFieldRejectsInvalidFormat() {
        JiraField date = field("deadline", "截止日期", JiraConstants.FIELD_DATE);
        assertThrows(BusinessException.class, () -> JiraFieldValues.normalize(date, "2026/1/1", null));
        // 2026-02-30 是非法日历日期，严格解析拒绝
        assertThrows(BusinessException.class, () -> JiraFieldValues.normalize(date, "2026-02-30", null));
        assertEquals("2026-12-01", JiraFieldValues.normalize(date, "2026-12-01", null));
    }

    @Test
    void selectValueMustBeExistingOption() {
        JiraField select = field("severity", "严重级别", JiraConstants.FIELD_SELECT);
        List<JiraFieldOption> options = List.of(option(1, "致命"), option(2, "严重"), option(3, "一般"));
        assertEquals("2", JiraFieldValues.normalize(select, "2", options));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> JiraFieldValues.normalize(select, "9", options));
        assertEquals("严重级别的取值不在选项范围内", ex.getMessage());
    }

    @Test
    void multiSelectRejectsDuplicateAndNormalizesOrder() {
        JiraField multi = field("labels", "附加标签", JiraConstants.FIELD_MULTI_SELECT);
        List<JiraFieldOption> options = List.of(option(1, "A"), option(2, "B"), option(3, "C"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> JiraFieldValues.normalize(multi, "1,1", options));
        assertEquals("附加标签不能包含重复选项", ex.getMessage());
        assertThrows(BusinessException.class,
                () -> JiraFieldValues.normalize(multi, "1,9", options));
        // 去空白、保持提交顺序
        assertEquals("2,1", JiraFieldValues.normalize(multi, " 2 , 1 ", options));
    }

    @Test
    void userValueMustBePositiveUserId() {
        JiraField user = field("owner", "负责人", JiraConstants.FIELD_USER);
        assertThrows(BusinessException.class, () -> JiraFieldValues.normalize(user, "abc", null));
        assertThrows(BusinessException.class, () -> JiraFieldValues.normalize(user, "0", null));
        assertThrows(BusinessException.class, () -> JiraFieldValues.normalize(user, "-5", null));
        assertEquals("3", JiraFieldValues.normalize(user, "3", null));
    }

    @Test
    void textFieldMaxLengthEnforced() {
        JiraField text = field("note", "备注", JiraConstants.FIELD_TEXT);
        assertEquals("一行说明", JiraFieldValues.normalize(text, " 一行说明 ", null));
        String tooLong = "a".repeat(1001);
        assertThrows(BusinessException.class, () -> JiraFieldValues.normalize(text, tooLong, null));
    }

    @Test
    void emptyValueNormalizesToNull() {
        assertNull(JiraFieldValues.normalize(field("note", "备注", JiraConstants.FIELD_TEXT), "  ", null));
        assertNull(JiraFieldValues.normalize(field("note", "备注", JiraConstants.FIELD_TEXT), null, null));
    }

    // ==================== 必填与默认值 ====================

    @Test
    void requiredMissingRejectedWithFieldName() {
        JiraField select = field("severity", "严重级别", JiraConstants.FIELD_SELECT);
        List<JiraFieldOption> options = List.of(option(3, "一般"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> JiraFieldValues.resolveSaving(select, 1, null, true, "", null, options));
        assertEquals("严重级别不能为空", ex.getMessage());
    }

    @Test
    void requiredSatisfiedByExistingValueWhenNotProvided() {
        JiraField select = field("severity", "严重级别", JiraConstants.FIELD_SELECT);
        List<JiraFieldOption> options = List.of(option(2, "严重"));
        // 未提交但已有历史值 → 通过
        assertEquals("2", JiraFieldValues.resolveSaving(select, 1, null, false, null, "2", options));
    }

    @Test
    void defaultValueAppliedWhenNothingProvided() {
        JiraField select = field("severity", "严重级别", JiraConstants.FIELD_SELECT);
        List<JiraFieldOption> options = List.of(option(3, "一般"));
        // 未提交且无历史值 → 默认值"一般"(选项3)生效
        assertEquals("3", JiraFieldValues.resolveSaving(select, 0, "3", false, null, null, options));
    }

    @Test
    void providedValueWinsOverDefaultAndExisting() {
        JiraField select = field("severity", "严重级别", JiraConstants.FIELD_SELECT);
        List<JiraFieldOption> options = List.of(option(1, "致命"), option(3, "一般"));
        assertEquals("1", JiraFieldValues.resolveSaving(select, 1, "3", true, "1", "3", options));
        // 提交空值=显式清除（非必填时清空）
        assertNull(JiraFieldValues.resolveSaving(select, 0, "3", true, "", "3", options));
    }

    @Test
    void nonRequiredFieldAllowsEmpty() {
        JiraField text = field("note", "备注", JiraConstants.FIELD_TEXT);
        assertNull(JiraFieldValues.resolveSaving(text, 0, null, true, "", null, null));
    }

    // ==================== 实体转换与展示 ====================

    @Test
    void toEntityWritesTypedColumnsAndRawOfRoundTrips() {
        JiraFieldValue numberEntity = JiraFieldValues.toEntity(1L,
                field("regress", "回归次数", JiraConstants.FIELD_NUMBER), "3");
        assertEquals(new BigDecimal("3"), numberEntity.getValNum());

        JiraFieldValue dateEntity = JiraFieldValues.toEntity(1L,
                field("deadline", "截止日期", JiraConstants.FIELD_DATE), "2026-12-01");
        assertEquals(LocalDate.of(2026, 12, 1), dateEntity.getValDate());
        assertEquals("2026-12-01", JiraFieldValues.rawOf(dateEntity, JiraConstants.FIELD_DATE));

        JiraFieldValue userEntity = JiraFieldValues.toEntity(1L,
                field("owner", "负责人", JiraConstants.FIELD_USER), "7");
        assertEquals(7L, userEntity.getValUserId());
        assertEquals("7", JiraFieldValues.rawOf(userEntity, JiraConstants.FIELD_USER));

        JiraFieldValue multiEntity = JiraFieldValues.toEntity(1L,
                field("labels", "附加标签", JiraConstants.FIELD_MULTI_SELECT), "2,1");
        assertEquals("2,1", multiEntity.getValOptionIds());
        // 数字值往返：去尾零
        JiraFieldValue num2 = JiraFieldValues.toEntity(1L,
                field("regress", "回归次数", JiraConstants.FIELD_NUMBER), "3.0");
        assertEquals("3", JiraFieldValues.rawOf(num2, JiraConstants.FIELD_NUMBER));
    }

    @Test
    void displayResolvesOptionsAndUsers() {
        assertEquals("致命,一般", JiraFieldValues.display(JiraConstants.FIELD_MULTI_SELECT, "1,3",
                java.util.Map.of(1L, "致命", 2L, "严重", 3L, "一般"), null));
        assertEquals("张伟", JiraFieldValues.display(JiraConstants.FIELD_USER, "2",
                null, java.util.Map.of(2L, "张伟")));
        // 停用字段的历史值展示解析不受启停影响（启停过滤在服务层表单上下文）
        assertEquals("一般", JiraFieldValues.display(JiraConstants.FIELD_SELECT, "3",
                java.util.Map.of(3L, "一般"), null));
        assertNull(JiraFieldValues.display(JiraConstants.FIELD_TEXT, null, null, null));
        assertTrue(JiraFieldValues.isEmpty(""));
    }
}
