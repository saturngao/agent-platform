package com.aip.platform.jira.workflow;

import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.dto.GraphEdge;
import com.aip.platform.workflow.dto.GraphNode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 转迁触发工作流测试（spec workflow-automation：转迁触发工作流引擎）
 *
 * <p>绑定已发布定义的转迁成功后异步触发 WorkflowEngine；实例可按 bizNo=JIRA-ISSUE-{id} 追溯；
 * 工作流失败不回滚转迁。</p>
 */
class JiraWorkflowTriggerTest extends JiraWorkflowH2Base {

    /** 造一个已发布的 start → end 工作流定义 */
    long seedPublishedDefinition() {
        GraphNode start = new GraphNode();
        start.setId("n1");
        start.setType("start");
        start.setName("开始");
        GraphNode end = new GraphNode();
        end.setId("n2");
        end.setType("end");
        end.setName("结束");
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(start, end));
        GraphEdge edge = new GraphEdge();
        edge.setSource("n1");
        edge.setTarget("n2");
        graph.setEdges(List.of(edge));
        try {
            String graphJson = objectMapper.writeValueAsString(graph);
            exec("INSERT INTO wf_definition (def_id, def_code, def_name, graph_json, status, published, published_version, version)"
                    + " VALUES (500, 'JIRA_FLOW', 'JIRA 转迁流程', '" + graphJson.replace("'", "''") + "', 1, 1, 1, 1)");
            // 基线快照（versioning spec：已发布对象须有 v1 快照，转迁触发走快照）
            exec("INSERT INTO wf_definition_version (def_id, version, graph_json, skill_ids_json, change_log, publish_by)"
                    + " VALUES (500, 1, '" + graphJson.replace("'", "''") + "', '[]', '基线快照', 'admin')");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return 500L;
    }

    @Test
    void transitionTriggersWorkflowWithBizNo() {
        long defId = seedPublishedDefinition();
        exec("INSERT INTO jira_transition (project_id, from_status_id, to_status_id, name,"
                + " allowed_roles, condition_expr, required_fields, workflow_def_id, sort, del_flag) VALUES "
                + "(1, 11, 12, '开始处理', '', '', '', " + defId + ", 1, 0)");
        seedAssignedIssue();
        buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(102L);
        p.setStatusId(12L);
        issueService.updateIssue(p);
        // 转迁即时生效
        assertEquals("12", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 102"));
        // 工作流实例创建并可按 bizNo 追溯（runAsync 用直连执行器 → 已完成）
        String status = queryValue("SELECT status FROM wf_instance WHERE biz_no = 'JIRA-ISSUE-102'");
        assertNotNull(status, "实例应回写业务单号 JIRA-ISSUE-102");
        assertEquals("SUCCESS", status);
        // start + end 两个节点运行记录
        assertEquals(2L, count("SELECT COUNT(1) FROM wf_node_run"));
    }

    @Test
    void workflowFailureDoesNotRollbackTransition() {
        // 定义画布不含 start → 引擎校验失败（异常完成），但转迁保持
        exec("INSERT INTO wf_definition (def_id, def_code, def_name, graph_json, status, published)"
                + " VALUES (501, 'BAD_FLOW', '坏流程', '{\"nodes\":[{\"id\":\"n1\",\"type\":\"end\"}],\"edges\":[]}', 1, 1)");
        exec("INSERT INTO jira_transition (project_id, from_status_id, to_status_id, name,"
                + " allowed_roles, condition_expr, required_fields, workflow_def_id, sort, del_flag) VALUES "
                + "(1, 11, 12, '开始处理', '', '', '', 501, 1, 0)");
        seedAssignedIssue();
        buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(102L);
        p.setStatusId(12L);
        issueService.updateIssue(p);
        assertEquals("12", queryValue("SELECT status_id FROM jira_issue WHERE issue_id = 102"),
                "工作流失败不回滚转迁");
    }

    @Test
    void unboundTransitionDoesNotCreateInstance() {
        exec("INSERT INTO jira_transition (project_id, from_status_id, to_status_id, name,"
                + " allowed_roles, condition_expr, required_fields, sort, del_flag) VALUES "
                + "(1, 11, 12, '开始处理', '', '', '', 1, 0)");
        seedAssignedIssue();
        buildIssueService();
        com.aip.platform.jira.entity.JiraIssue p = new com.aip.platform.jira.entity.JiraIssue();
        p.setIssueId(102L);
        p.setStatusId(12L);
        issueService.updateIssue(p);
        assertEquals(0L, count("SELECT COUNT(1) FROM wf_instance"));
        assertEquals(0L, count("SELECT COUNT(1) FROM wf_instance WHERE biz_no LIKE 'JIRA-ISSUE-%'"));
    }
}
