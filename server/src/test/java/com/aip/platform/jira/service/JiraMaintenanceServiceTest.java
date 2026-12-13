package com.aip.platform.jira.service;

import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.entity.JiraComponent;
import com.aip.platform.jira.entity.JiraEpic;
import com.aip.platform.jira.entity.JiraIssueLink;
import com.aip.platform.jira.entity.JiraIssueType;
import com.aip.platform.jira.entity.JiraLabel;
import com.aip.platform.jira.entity.JiraStatus;
import com.aip.platform.jira.vo.JiraIssueLinkVO;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 维护入口补齐（验收缺口 G1-G6）测试：
 * 唯一性、被引用保护、删除联动、关联双向查询、自关联/重复关联拒绝、数据权限过滤。
 */
class JiraMaintenanceServiceTest extends JiraMaintenanceH2Base {

    // ==================== G4 Epic ====================

    @Test
    void epicCreateAndDuplicateNameRejected() {
        JiraEpic epic = new JiraEpic();
        epic.setProjectId(1L);
        epic.setName("支付域");
        epic.setColor("#409eff");
        JiraEpic created = epicService.insertEpic(epic);
        assertNotNull(created.getEpicId());
        assertEquals("OPEN", created.getStatus());
        assertEquals(0, created.getDone());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> epicService.insertEpic(epic("支付域")));
        assertTrue(ex.getMessage().contains("已存在"));

        // 空名称拒绝
        assertThrows(BusinessException.class, () -> epicService.insertEpic(epic(" ")));
        // 项目内唯一：另一项目同名允许
        JiraEpic other = epic("支付域");
        other.setProjectId(2L);
        assertNotNull(epicService.insertEpic(other).getEpicId());
    }

    @Test
    void epicUpdateAndDeleteClearsIssueEpic() {
        JiraEpic created = epicService.insertEpic(epic("支付域"));
        exec("UPDATE jira_issue SET epic_id = " + created.getEpicId() + " WHERE issue_id = 101");
        assertEquals(String.valueOf(created.getEpicId()), queryValue(
                "SELECT epic_id FROM jira_issue WHERE issue_id = 101"));

        JiraEpic patch = new JiraEpic();
        patch.setEpicId(created.getEpicId());
        patch.setName("支付域二期");
        patch.setStatus("CLOSED");
        patch.setDone(1);
        assertEquals(1, epicService.updateEpic(patch));
        assertEquals("支付域二期", queryValue("SELECT name FROM jira_epic WHERE epic_id = " + created.getEpicId()));

        // 无效状态拒绝
        JiraEpic bad = new JiraEpic();
        bad.setEpicId(created.getEpicId());
        bad.setStatus("PAUSED");
        assertThrows(BusinessException.class, () -> epicService.updateEpic(bad));

        // 删除：引用其的 Issue 置空 epic_id（分组消失，Issue 不受影响）
        assertEquals(1, epicService.deleteEpics(List.of(created.getEpicId())));
        assertNull(queryValue("SELECT epic_id FROM jira_issue WHERE issue_id = 101"));
        assertEquals(1, count("SELECT COUNT(*) FROM jira_epic WHERE epic_id = " + created.getEpicId()
                + " AND del_flag = 2"));
    }

    // ==================== G2 标签 ====================

    @Test
    void labelCreateDuplicateAndPerProjectUnique() {
        JiraLabel label = labelService.insertLabel(label("性能"));
        assertNotNull(label.getLabelId());

        assertThrows(BusinessException.class, () -> labelService.insertLabel(label("性能")));
        // 另一项目同名允许（项目内唯一语义）
        JiraLabel other = label("性能");
        other.setProjectId(2L);
        assertNotNull(labelService.insertLabel(other).getLabelId());
    }

    @Test
    void labelDeleteRemovesFromAllIssues() {
        // NRM-1 label_ids = "1,2"（种子），删除标签 1 后应剩 "2"（Issue 本身不受影响）
        assertEquals(1, labelService.deleteLabels(List.of(1L)));
        assertEquals("2", queryValue("SELECT label_ids FROM jira_issue WHERE issue_id = 101"));
        // 删除标签 2 后置空
        assertEquals(1, labelService.deleteLabels(List.of(2L)));
        assertNull(queryValue("SELECT label_ids FROM jira_issue WHERE issue_id = 101"));
        assertEquals("登录页 500", queryValue("SELECT title FROM jira_issue WHERE issue_id = 101"));

        // 编辑重命名（唯一校验排除自身）
        JiraLabel created = labelService.insertLabel(label("性能"));
        JiraLabel patch = new JiraLabel();
        patch.setLabelId(created.getLabelId());
        patch.setName("性能优化");
        assertEquals(1, labelService.updateLabel(patch));
    }

    // ==================== G3 组件 ====================

    @Test
    void componentCrudWithAssigneeValidation() {
        JiraComponent component = new JiraComponent();
        component.setProjectId(1L);
        component.setName("网关");
        component.setDescription("API 网关模块");
        component.setDefaultAssigneeId(2L);
        JiraComponent created = componentService.insertComponent(component);
        assertNotNull(created.getComponentId());
        // 列表回填默认经办人姓名
        assertEquals("张伟", componentService.selectComponents(1L).stream()
                .filter(c -> c.getComponentId().equals(created.getComponentId()))
                .findFirst().orElseThrow().getDefaultAssigneeName());

        // 不存在的默认经办人拒绝
        JiraComponent bad = new JiraComponent();
        bad.setProjectId(1L);
        bad.setName("支付");
        bad.setDefaultAssigneeId(99L);
        assertThrows(BusinessException.class, () -> componentService.insertComponent(bad));

        // 项目内名称唯一
        assertThrows(BusinessException.class, () -> componentService.insertComponent(component("网关")));
    }

    @Test
    void componentDeleteClearsIssueComponent() {
        JiraComponent created = componentService.insertComponent(component("网关"));
        exec("UPDATE jira_issue SET component_id = " + created.getComponentId() + " WHERE issue_id = 101");
        assertEquals(1, componentService.deleteComponents(List.of(created.getComponentId())));
        assertNull(queryValue("SELECT component_id FROM jira_issue WHERE issue_id = 101"));
    }

    // ==================== G5 Issue 类型 ====================

    @Test
    void typeCreateDisableAndReferenceProtection() {
        JiraIssueType type = new JiraIssueType();
        type.setProjectId(1L);
        type.setName("需求");
        JiraIssueType created = typeService.insertType(type);
        assertNotNull(created.getTypeId());
        assertEquals(1, created.getEnabled());
        // 排序自动追加在已有类型之后
        assertTrue(created.getSort() > 2);

        // 项目内名称唯一
        assertThrows(BusinessException.class, () -> typeService.insertType(type("需求")));

        // 停用：仅改标记，不影响既有 Issue（读取侧 options 过滤 enabled=1 已由前序验收覆盖）
        JiraIssueType patch = new JiraIssueType();
        patch.setTypeId(31L);
        patch.setEnabled(0);
        assertEquals(1, typeService.updateType(patch));
        assertEquals("0", queryValue("SELECT enabled FROM jira_issue_type WHERE type_id = 31"));
        assertEquals("101", queryValue("SELECT issue_id FROM jira_issue WHERE issue_id = 101"));

        // 删除被引用保护：类型 31 被 Issue 101 使用
        BusinessException ex = assertThrows(BusinessException.class, () -> typeService.deleteTypes(List.of(31L)));
        assertTrue(ex.getMessage().contains("停用"));
        // 未被引用的新类型可删
        assertEquals(1, typeService.deleteTypes(List.of(created.getTypeId())));
    }

    @Test
    void typeDeleteProtectedByFieldBinding() {
        exec("INSERT INTO jira_field_binding (binding_id, field_id, project_id, issue_type_id, required, del_flag) "
                + "VALUES (1, 1, 1, 32, 0, 0)");
        BusinessException ex = assertThrows(BusinessException.class, () -> typeService.deleteTypes(List.of(32L)));
        assertTrue(ex.getMessage().contains("字段绑定"));
    }

    // ==================== G6 状态 ====================

    @Test
    void statusCreateCategoryValidationAndUnique() {
        JiraStatus status = new JiraStatus();
        status.setProjectId(1L);
        status.setName("待验收");
        status.setCategory("DOING");
        JiraStatus created = statusService.insertStatus(status);
        assertNotNull(created.getStatusId());
        assertTrue(created.getSort() > 3);

        // 类别非法拒绝
        JiraStatus bad = new JiraStatus();
        bad.setProjectId(1L);
        bad.setName("暂停");
        bad.setCategory("BLOCKED");
        assertThrows(BusinessException.class, () -> statusService.insertStatus(bad));

        // 项目内名称唯一
        assertThrows(BusinessException.class, () -> statusService.insertStatus(status("待办")));

        // 编辑改类别与排序
        JiraStatus patch = new JiraStatus();
        patch.setStatusId(created.getStatusId());
        patch.setCategory("TODO");
        patch.setSort(0);
        assertEquals(1, statusService.updateStatus(patch));
        assertEquals("TODO", queryValue("SELECT category FROM jira_status WHERE status_id = "
                + created.getStatusId()));
    }

    @Test
    void statusDeleteProtectedByIssueTransitionAndColumn() {
        // 被 Issue 占用（NRM-1 处于状态 11）
        BusinessException byIssue = assertThrows(BusinessException.class,
                () -> statusService.deleteStatuses(List.of(11L)));
        assertTrue(byIssue.getMessage().contains("占用"));

        // 未被占用的状态 13：先被转迁规则引用 → 拒绝
        exec("INSERT INTO jira_transition (transition_id, project_id, from_status_id, to_status_id, "
                + "name, del_flag) VALUES (1, 1, 12, 13, '完成', 0)");
        BusinessException byRule = assertThrows(BusinessException.class,
                () -> statusService.deleteStatuses(List.of(13L)));
        assertTrue(byRule.getMessage().contains("转迁规则"));

        // 解除规则引用后又被看板列引用 → 拒绝（外部 JDBC 改动需清 SqlSession 一级缓存）
        exec("DELETE FROM jira_transition");
        session.clearCache();
        exec("INSERT INTO jira_board_column (column_id, board_id, status_id, name, sort, del_flag) "
                + "VALUES (1, 1, 13, '完成', 3, 0)");
        BusinessException byColumn = assertThrows(BusinessException.class,
                () -> statusService.deleteStatuses(List.of(13L)));
        assertTrue(byColumn.getMessage().contains("看板列"), byColumn.getMessage());

        // 全部解除后可删
        exec("DELETE FROM jira_board_column");
        session.clearCache();
        assertEquals(1, statusService.deleteStatuses(List.of(13L)));
    }

    // ==================== G1 Issue 关联 ====================

    @Test
    void linkBlocksBidirectionalDisplay() {
        // NRM-1 阻塞 NRM-2：A 侧 OUT「阻塞」，B 侧 IN「被阻塞」
        JiraIssueLink link = linkService.insertLink(101L, 102L, "BLOCKS");
        assertNotNull(link.getLinkId());

        List<JiraIssueLinkVO> fromSide = linkService.selectLinksForIssue(101L);
        assertEquals(1, fromSide.size());
        assertEquals("OUT", fromSide.get(0).getDirection());
        assertEquals("BLOCKS", fromSide.get(0).getLinkType());
        assertEquals("NRM-2", fromSide.get(0).getIssueNo());
        assertEquals("首页白屏", fromSide.get(0).getTitle());
        assertEquals("进行中", fromSide.get(0).getStatusName());

        List<JiraIssueLinkVO> toSide = linkService.selectLinksForIssue(102L);
        assertEquals(1, toSide.size());
        assertEquals("IN", toSide.get(0).getDirection());
        assertEquals("NRM-1", toSide.get(0).getIssueNo());

        // 双方留痕（关联变更历史）
        assertEquals(2, count("SELECT COUNT(*) FROM jira_change_history WHERE field_name = '关联'"));
    }

    @Test
    void linkSelfDuplicateAndCrossProjectRejected() {
        // 自关联拒绝
        BusinessException self = assertThrows(BusinessException.class,
                () -> linkService.insertLink(101L, 101L, "BLOCKS"));
        assertTrue(self.getMessage().contains("自己"));

        // 非法类型拒绝
        assertThrows(BusinessException.class, () -> linkService.insertLink(101L, 102L, "PARENT_OF"));

        // 跨项目拒绝
        BusinessException cross = assertThrows(BusinessException.class,
                () -> linkService.insertLink(101L, 201L, "BLOCKS"));
        assertTrue(cross.getMessage().contains("同一项目"));

        // 同一对同类型重复拒绝
        linkService.insertLink(101L, 102L, "BLOCKS");
        assertThrows(BusinessException.class, () -> linkService.insertLink(101L, 102L, "BLOCKS"));

        // 对称类型反向同类型拒绝（RELATES）
        linkService.insertLink(101L, 102L, "RELATES");
        assertThrows(BusinessException.class, () -> linkService.insertLink(102L, 101L, "RELATES"));
        // BLOCKS 有向：反向为不同关联，允许
        assertNotNull(linkService.insertLink(102L, 101L, "BLOCKS").getLinkId());

        // 不存在的 Issue 拒绝
        assertThrows(BusinessException.class, () -> linkService.insertLink(101L, 999L, "BLOCKS"));
    }

    @Test
    void linkDeleteThenRecreateResurrects() {
        JiraIssueLink link = linkService.insertLink(101L, 102L, "BLOCKS");
        assertEquals(1, linkService.deleteLink(link.getLinkId()));
        assertEquals(0, linkService.selectLinksForIssue(101L).size());
        // 逻辑删除行仍占 uk_link：重建走复活路径，不撞唯一键
        JiraIssueLink again = linkService.insertLink(101L, 102L, "BLOCKS");
        assertEquals(link.getLinkId(), again.getLinkId());
        assertEquals(1, linkService.selectLinksForIssue(101L).size());
    }

    @Test
    void linkInvisiblePeerFilteredByDataPermission() {
        linkService.insertLink(101L, 102L, "BLOCKS");
        // 非成员非经办人（lisi）：对端 Issue 不可见 → 关联区为空；建立关联也被拒
        loginAs(3L, "lisi", false);
        assertTrue(linkService.selectLinksForIssue(101L).isEmpty());
        assertThrows(BusinessException.class, () -> linkService.insertLink(101L, 102L, "RELATES"));
    }

    @Test
    void linksDeletedWhenIssueDeleted() {
        linkService.insertLink(101L, 102L, "BLOCKS");
        linkService.insertLink(102L, 101L, "RELATES");
        linkService.deleteLinksByIssue(101L);
        assertEquals(0, count("SELECT COUNT(*) FROM jira_issue_link WHERE del_flag = 0"));
    }

    // ==================== 辅助构造 ====================

    private static JiraEpic epic(String name) {
        JiraEpic epic = new JiraEpic();
        epic.setProjectId(1L);
        epic.setName(name);
        return epic;
    }

    private static JiraLabel label(String name) {
        JiraLabel label = new JiraLabel();
        label.setProjectId(1L);
        label.setName(name);
        return label;
    }

    private static JiraComponent component(String name) {
        JiraComponent component = new JiraComponent();
        component.setProjectId(1L);
        component.setName(name);
        return component;
    }

    private static JiraIssueType type(String name) {
        JiraIssueType type = new JiraIssueType();
        type.setProjectId(1L);
        type.setName(name);
        return type;
    }

    private static JiraStatus status(String name) {
        JiraStatus status = new JiraStatus();
        status.setProjectId(1L);
        status.setName(name);
        status.setCategory("TODO");
        return status;
    }
}
