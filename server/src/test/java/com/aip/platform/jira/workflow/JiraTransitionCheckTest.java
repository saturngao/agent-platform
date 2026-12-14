package com.aip.platform.jira.workflow;

import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.service.IJiraIssueService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 转迁校验链测试（spec workflow-automation：规则存在→角色→条件→必填字段，任一失败拒绝且数据不变）
 */
class JiraTransitionCheckTest extends JiraWorkflowH2Base {

    /** 转迁规则（可指定角色/条件/必填） */
    void rule(String allowedRoles, String conditionExpr, String requiredFields) {
        exec("INSERT INTO jira_transition (project_id, from_status_id, to_status_id, name,"
                + " allowed_roles, condition_expr, required_fields, sort, del_flag) VALUES "
                + "(1, 11, 12, '开始处理', '" + (allowedRoles == null ? "" : allowedRoles) + "',"
                + " '" + (conditionExpr == null ? "" : conditionExpr) + "',"
                + " '" + (requiredFields == null ? "" : requiredFields) + "', 1, 0)");
    }

    @Test
    void noRuleTransitionRejected() {
        seedIssue();
        IJiraIssueService service = buildIssueService();
        BusinessException e = assertThrows(BusinessException.class, () -> {
            com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
            p.setIssueId(101L);
            p.setStatusId(12L);
            service.updateIssue(p);
        });
        assertTrue(e.getMessage().contains("转迁规则不存在"));
        // 数据不变
        assertEquals("11", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 101"));
    }

    @Test
    void requiredAssigneeMissingRejected() {
        rule(null, null, "[\"assignee_id\"]");
        seedIssue();
        IJiraIssueService service = buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(101L);
        p.setStatusId(12L);
        BusinessException e = assertThrows(BusinessException.class, () -> service.updateIssue(p));
        assertEquals("请先指派经办人", e.getMessage());
        assertEquals("11", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 101"));
    }

    @Test
    void requiredAssigneeFilledViaPatchPasses() {
        rule(null, null, "[\"assignee_id\"]");
        seedIssue();
        IJiraIssueService service = buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(101L);
        p.setStatusId(12L);
        p.setAssigneeId(2L);
        p.setAssigneeName("张伟");
        service.updateIssue(p);
        assertEquals("12", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 101"));
    }

    @Test
    void roleMismatchRejected() {
        rule("ADMIN", null, null);
        seedIssue();
        // lisi 为普通成员（MEMBER），规则仅项目管理员可执行
        exec("INSERT INTO jira_project_member (project_id, user_id, role, del_flag) VALUES (1, 3, 'MEMBER', 0)");
        loginAs(3L, "lisi", false);
        IJiraIssueService service = buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(101L);
        p.setStatusId(12L);
        BusinessException e = assertThrows(BusinessException.class, () -> service.updateIssue(p));
        assertTrue(e.getMessage().contains("权限不足"));
        assertEquals("11", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 101"));
    }

    @Test
    void roleMatchPasses() {
        rule("ADMIN", null, null);
        seedIssue();
        // admin 为超管（视为项目管理员）
        IJiraIssueService service = buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(101L);
        p.setStatusId(12L);
        service.updateIssue(p);
        assertEquals("12", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 101"));
    }

    @Test
    void conditionNotSatisfiedRejected() {
        rule(null, "priority = HIGHEST", null);
        seedIssue(); // priority = MEDIUM
        IJiraIssueService service = buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(101L);
        p.setStatusId(12L);
        BusinessException e = assertThrows(BusinessException.class, () -> service.updateIssue(p));
        assertTrue(e.getMessage().contains("转迁条件不满足"));
        assertEquals("11", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 101"));
    }

    @Test
    void conditionSatisfiedPasses() {
        rule(null, "priority = MEDIUM and assignee IS EMPTY", null);
        seedIssue();
        IJiraIssueService service = buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(101L);
        p.setStatusId(12L);
        service.updateIssue(p);
        assertEquals("12", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 101"));
    }

    @Test
    void rejectionOrderRuleFirst() {
        // 无规则 + 缺必填 + 角色不符 → 首个失败原因是"规则不存在"（校验链顺序）
        seedIssue();
        IJiraIssueService service = buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(101L);
        p.setStatusId(12L);
        BusinessException e = assertThrows(BusinessException.class, () -> service.updateIssue(p));
        assertTrue(e.getMessage().contains("转迁规则不存在"));
    }

    @Test
    void bulkTransitionRejectedWhenAnyIssueMissingRule() {
        seedIssue();
        seedAssignedIssue();
        IJiraIssueService service = buildIssueService();
        assertThrows(BusinessException.class, () -> service.transitionIssues(java.util.List.of(101L, 102L), 12L));
        assertEquals("11", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 101"));
        assertEquals("11", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 102"));
    }

    @Test
    void bulkTransitionSuccessWritesHistoryAndAggregatedNotify() {
        rule(null, null, null);
        seedIssue();
        seedAssignedIssue();
        // 再造一条同经办人 Issue，批量后 zhangwei 应收到 1 条聚合通知（batch_ids 含两个编号）
        exec("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id, title,"
                + " assignee_id, assignee_name, reporter_id, priority, backlog_rank, del_flag) VALUES"
                + " (103, 'NRM-3', 1, 31, 11, '导出乱码', 2, '张伟', 1, 'LOW', 3000.0, 0)");
        IJiraIssueService service = buildIssueService();
        int n = service.transitionIssues(java.util.List.of(101L, 102L, 103L), 12L);
        assertEquals(3, n);
        assertEquals("12", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 101"));
        assertEquals("12", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 102"));
        assertEquals("12", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 103"));
        // 三条 BULK 来源历史
        assertEquals(3, count("SELECT COUNT(1) FROM jira_change_history WHERE source = 'BULK'"));
        // zhangwei 仅 1 条聚合通知，batch_ids 列出其涉及的两个编号（101 为 admin 报告且未指派，
        // zhangwei 不涉及 → 其聚合通知只含 102/103；admin 为操作人被排除）
        assertEquals(1L, count("SELECT COUNT(1) FROM jira_notification WHERE user_id = 2"
                + " AND event_type = 'TRANSITIONED' AND batch_ids LIKE '%NRM-2%' AND batch_ids LIKE '%NRM-3%'"));
    }
}
