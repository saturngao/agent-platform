package com.aip.platform.jira.workflow;

import com.aip.platform.common.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 自动化规则执行器测试（spec workflow-automation 自动化规则）
 *
 * <p>核心场景：指派即转迁（ASSIGNED 触发 + TRANSITION 动作），历史来源为 AUTOMATION。</p>
 */
class JiraAutomationTest extends JiraWorkflowH2Base {

    void rule(String trigger, String conditionJson, String actionJson) {
        exec("INSERT INTO jira_automation_rule (project_id, name, trigger, condition_json, action_json,"
                + " enabled, del_flag) VALUES (1, '自动化测试规则', '" + trigger + "',"
                + " '" + (conditionJson == null ? "" : conditionJson) + "',"
                + " '" + actionJson + "', 1, 0)");
    }

    void transitionRule() {
        exec("INSERT INTO jira_transition (project_id, from_status_id, to_status_id, name,"
                + " allowed_roles, condition_expr, required_fields, sort, del_flag) VALUES "
                + "(1, 11, 12, '开始处理', '', '', '', 1, 0)");
    }

    @Test
    void assignTriggersTransitionAndHistorySourceIsAutomation() {
        // 规则：被指派时转迁为"进行中"
        rule("ASSIGNED", null, "{\"action\":\"TRANSITION\",\"statusId\":12}");
        transitionRule();
        seedIssue(); // 待办、未指派
        buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(101L);
        p.setAssigneeId(2L);
        p.setAssigneeName("张伟");
        issueService.updateIssue(p);
        // 状态已转迁
        assertEquals("12", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 101"));
        // 历史来源为 AUTOMATION（经办人变更来源 LIST、状态变更来源 AUTOMATION）
        assertEquals(1L, count("SELECT COUNT(1) FROM jira_change_history WHERE issue_id = 101"
                + " AND field_name = '状态' AND source = 'AUTOMATION'"));
        String source = queryValue("SELECT source FROM jira_change_history WHERE issue_id = 101"
                + " AND field_name = '状态'");
        assertEquals("AUTOMATION", source);
    }

    @Test
    void automationDoesNotLoopWhenTransitionFiresTransitionRules() {
        // ASSIGNED → TRANSITION 动作；再配一个 TRANSITIONED 触发规则（若做环路会死循环/堆栈溢出）
        rule("ASSIGNED", null, "{\"action\":\"TRANSITION\",\"statusId\":12}");
        rule("TRANSITIONED", null, "{\"action\":\"NOTIFY\",\"content\":\"状态变更\"}");
        transitionRule();
        seedIssue();
        buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(101L);
        p.setAssigneeId(2L);
        p.setAssigneeName("张伟");
        issueService.updateIssue(p);
        assertEquals("12", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 101"));
    }

    @Test
    void disabledRuleDoesNotFire() {
        exec("INSERT INTO jira_automation_rule (project_id, name, trigger, condition_json, action_json,"
                + " enabled, del_flag) VALUES (1, '停用规则', 'ASSIGNED', '',"
                + " '{\"action\":\"TRANSITION\",\"statusId\":12}', 0, 0)");
        transitionRule();
        seedIssue();
        buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(101L);
        p.setAssigneeId(2L);
        p.setAssigneeName("张伟");
        issueService.updateIssue(p);
        // 规则停用：状态未变
        assertEquals("11", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 101"));
    }

    @Test
    void conditionFiltersTrigger() {
        // 仅当优先级为 HIGHEST 时转迁；NRM-1 为 MEDIUM → 不动作
        rule("ASSIGNED", "{\"conditions\":[{\"field\":\"priority\",\"operator\":\"=\",\"value\":\"HIGHEST\"}]}",
                "{\"action\":\"TRANSITION\",\"statusId\":12}");
        transitionRule();
        seedIssue();
        buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(101L);
        p.setAssigneeId(2L);
        p.setAssigneeName("张伟");
        issueService.updateIssue(p);
        assertEquals("11", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 101"));
    }

    @Test
    void actionFailureRecordedAndEventNotAffected() {
        // TRANSITION 动作但转迁规则不存在 → 动作失败，历史记 AUTOMATION 失败，指派本身不受影响
        rule("ASSIGNED", null, "{\"action\":\"TRANSITION\",\"statusId\":12}");
        seedIssue(); // 无转迁规则
        buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(101L);
        p.setAssigneeId(2L);
        p.setAssigneeName("张伟");
        issueService.updateIssue(p);
        // 指派已生效
        assertEquals("2", queryValue("SELECT assignee_id FROM jira_issue WHERE issue_id = 101"));
        // 动作失败被记录（自动化失败留痕）
        String newValue = queryValue("SELECT new_value FROM jira_change_history WHERE issue_id = 101"
                + " AND field_name = '自动化规则'");
        assertTrue(newValue != null && newValue.contains("执行失败"));
    }

    @Test
    void createdTriggerFiresSetField() {
        rule("CREATED", null, "{\"action\":\"SET_FIELD\",\"field\":\"priority\",\"value\":\"HIGH\"}");
        seedIssue(); // MEDIUM
        buildIssueService();
        com.aip.platform.jira.entity.JiraIssue issue = new com.aip.platform.jira.entity.JiraIssue();
        issue.setIssueId(101L);
        issue.setProjectId(1L);
        automationService.fireCreated(issue);
        assertEquals("HIGH", queryValue("SELECT priority FROM jira_issue WHERE issue_id = 101"));
    }

    @Test
    void ruleValidationRejectsUnknownTrigger() {
        buildIssueService();
        com.aip.platform.jira.automation.JiraAutomationService automation =
                new com.aip.platform.jira.automation.JiraAutomationService(
                        session.getMapper(com.aip.platform.jira.mapper.JiraAutomationRuleMapper.class),
                        session.getMapper(com.aip.platform.jira.mapper.JiraIssueMapper.class),
                        session.getMapper(com.aip.platform.jira.mapper.JiraStatusMapper.class),
                        session.getMapper(com.aip.platform.jira.mapper.JiraWatcherMapper.class),
                        notifyService,
                        new com.aip.platform.jira.automation.JiraChangeHistoryService(
                                session.getMapper(com.aip.platform.jira.mapper.JiraChangeHistoryMapper.class),
                                session.getMapper(com.aip.platform.jira.mapper.JiraStatusMapper.class),
                                session.getMapper(com.aip.platform.jira.mapper.JiraEpicMapper.class),
                                session.getMapper(com.aip.platform.jira.mapper.JiraComponentMapper.class),
                                session.getMapper(com.aip.platform.jira.mapper.JiraLabelMapper.class),
                                session.getMapper(com.aip.platform.jira.mapper.JiraSprintMapper.class),
                                session.getMapper(com.aip.platform.jira.mapper.JiraVersionMapper.class),
                                fieldService),
                        new com.aip.platform.jira.automation.JiraWebhookService(
                                session.getMapper(com.aip.platform.jira.mapper.JiraWebhookMapper.class),
                                session.getMapper(com.aip.platform.jira.mapper.JiraWebhookLogMapper.class),
                                projectService,
                                new com.fasterxml.jackson.databind.ObjectMapper(),
                                Runnable::run),
                        projectService,
                        issueService,
                        new com.fasterxml.jackson.databind.ObjectMapper());
        com.aip.platform.jira.entity.JiraAutomationRule rule =
                new com.aip.platform.jira.entity.JiraAutomationRule();
        rule.setProjectId(1L);
        rule.setName("非法触发器");
        rule.setTrigger("DELETED");
        rule.setActionJson("{\"action\":\"NOTIFY\"}");
        BusinessException e = org.junit.jupiter.api.Assertions.assertThrows(BusinessException.class,
                () -> automation.insertRule(rule));
        assertTrue(e.getMessage().contains("触发器不合法"));
    }
}
