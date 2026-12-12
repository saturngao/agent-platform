package com.aip.platform.jira.util;

import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.entity.JiraIssue;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JIRA 纯逻辑校验单元测试
 */
class JiraValidatorsTest {

    // ==================== 项目键 ====================

    @Test
    void normalizeKeyShouldUpperAndTrim() {
        assertEquals("NRM", JiraValidators.normalizeKey(" nrm "));
        assertEquals("AIP2", JiraValidators.normalizeKey("aip2"));
    }

    @Test
    void normalizeKeyShouldRejectBlank() {
        assertThrows(BusinessException.class, () -> JiraValidators.normalizeKey("  "));
        assertThrows(BusinessException.class, () -> JiraValidators.normalizeKey(null));
    }

    @Test
    void normalizeKeyShouldRejectIllegalFormat() {
        // 过短
        assertThrows(BusinessException.class, () -> JiraValidators.normalizeKey("A"));
        // 过长（11 位）
        assertThrows(BusinessException.class, () -> JiraValidators.normalizeKey("ABCDEFGHIJK"));
        // 非法字符
        assertThrows(BusinessException.class, () -> JiraValidators.normalizeKey("AB-1"));
        assertThrows(BusinessException.class, () -> JiraValidators.normalizeKey("新零售"));
        // 大小写不敏感的重复由 Service 结合数据库校验，这里只校验格式
        assertTrue(true);
    }

    // ==================== 子任务层级 ====================

    @Test
    void subtaskUnderSubtaskShouldBeRejected() {
        JiraIssue parent = new JiraIssue();
        parent.setParentId(9L); // 父级本身已是子任务
        BusinessException ex = assertThrows(BusinessException.class,
                () -> JiraValidators.assertSubtaskDepth(parent));
        assertTrue(ex.getMessage().contains("超出允许的任务层级"));
    }

    @Test
    void topLevelParentShouldPass() {
        JiraIssue parent = new JiraIssue();
        parent.setParentId(0L);
        assertDoesNotThrow(() -> JiraValidators.assertSubtaskDepth(parent));
        parent.setParentId(null);
        assertDoesNotThrow(() -> JiraValidators.assertSubtaskDepth(parent));
    }

    // ==================== 编号 ====================

    @Test
    void buildIssueNoShouldConcatKeyAndSeq() {
        assertEquals("NRM-1", JiraValidators.buildIssueNo("NRM", 1));
        assertEquals("AIP-1024", JiraValidators.buildIssueNo("AIP", 1024));
    }

    @Test
    void buildIssueNoShouldRejectIllegalArgs() {
        assertThrows(BusinessException.class, () -> JiraValidators.buildIssueNo(null, 1));
        assertThrows(BusinessException.class, () -> JiraValidators.buildIssueNo(" ", 1));
        assertThrows(BusinessException.class, () -> JiraValidators.buildIssueNo("NRM", 0));
    }

    // ==================== 标题 ====================

    @Test
    void titleShouldNotBeBlank() {
        assertThrows(BusinessException.class, () -> JiraValidators.assertTitle(null));
        assertThrows(BusinessException.class, () -> JiraValidators.assertTitle("   "));
    }

    @Test
    void titleLengthShouldBeLimited() {
        assertThrows(BusinessException.class, () -> JiraValidators.assertTitle("标".repeat(201)));
        assertDoesNotThrow(() -> JiraValidators.assertTitle("标".repeat(200)));
    }
}
