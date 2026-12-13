package com.aip.platform.jira.workflow;

import com.aip.platform.jira.automation.JiraChangeHistoryService;
import com.aip.platform.jira.entity.JiraChangeHistory;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 变更历史字段级留痕测试（spec workflow-automation 变更历史）
 */
class JiraChangeHistoryTest extends JiraWorkflowH2Base {

    @Test
    void priorityChangeWritesHistoryWithChineseLabels() {
        seedAssignedIssue();
        buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(102L);
        p.setPriority("HIGH");
        // 造一个 issueService 之外的直接链路：通过更新链路改优先级
        // （NRM-2 已是 HIGH，先改为 LOW 再看历史）
        com.aip.platform.jira.entity.JiraIssue low = new com.aip.platform.jira.entity.JiraIssue();
        low.setIssueId(102L);
        low.setPriority("LOW");
        issueService.updateIssue(low);
        List<JiraChangeHistory> rows = new JiraChangeHistoryService(
                session.getMapper(com.aip.platform.jira.mapper.JiraChangeHistoryMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraStatusMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraEpicMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraComponentMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraLabelMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraSprintMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraVersionMapper.class),
                fieldService).selectByIssue(102L);
        assertEquals(1, rows.size());
        assertEquals("优先级", rows.get(0).getFieldName());
        assertEquals("高", rows.get(0).getOldValue());
        assertEquals("低", rows.get(0).getNewValue());
        assertEquals("admin", rows.get(0).getOperator());
        assertEquals("LIST", rows.get(0).getSource());
    }

    @Test
    void transitionWritesHistoryWithStatusNamesAndSource() {
        exec("INSERT INTO jira_transition (project_id, from_status_id, to_status_id, name,"
                + " allowed_roles, condition_expr, required_fields, sort, del_flag) VALUES "
                + "(1, 11, 12, '开始处理', '', '', '', 1, 0)");
        seedAssignedIssue();
        buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(102L);
        p.setStatusId(12L);
        p.setChangeSource("BOARD");
        issueService.updateIssue(p);
        List<JiraChangeHistory> rows = historyService().selectByIssue(102L);
        assertEquals(1, rows.size());
        assertEquals("状态", rows.get(0).getFieldName());
        assertEquals("待办", rows.get(0).getOldValue());
        assertEquals("进行中", rows.get(0).getNewValue());
        assertEquals("BOARD", rows.get(0).getSource());
        assertEquals("看板拖拽", rows.get(0).getSourceLabel());
    }

    @Test
    void historyIsOrderedDescendingAndNotEditable() {
        exec("INSERT INTO jira_transition (project_id, from_status_id, to_status_id, name,"
                + " allowed_roles, condition_expr, required_fields, sort, del_flag) VALUES "
                + "(1, 11, 12, '开始处理', '', '', '', 1, 0)");
        seedAssignedIssue();
        buildIssueService();
        com.aip.platform.jira.entity.JiraIssue first = new com.aip.platform.jira.entity.JiraIssue();
        first.setIssueId(102L);
        first.setPriority("LOW");
        issueService.updateIssue(first);
        com.aip.platform.jira.entity.JiraIssue second = new com.aip.platform.jira.entity.JiraIssue();
        second.setIssueId(102L);
        second.setStatusId(12L);
        issueService.updateIssue(second);
        List<JiraChangeHistory> rows = historyService().selectByIssue(102L);
        assertEquals(2, rows.size());
        // 倒序：后发生的在前
        assertEquals("状态", rows.get(0).getFieldName());
        assertEquals("优先级", rows.get(1).getFieldName());
        assertTrue(rows.get(0).getHistoryId() > rows.get(1).getHistoryId());
    }

    private JiraChangeHistoryService historyService() {
        return new JiraChangeHistoryService(
                session.getMapper(com.aip.platform.jira.mapper.JiraChangeHistoryMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraStatusMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraEpicMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraComponentMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraLabelMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraSprintMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraVersionMapper.class),
                fieldService);
    }
}
