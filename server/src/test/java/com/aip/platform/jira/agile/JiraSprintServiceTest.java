package com.aip.platform.jira.agile;

import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraSprint;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraSprintMapper;
import com.aip.platform.jira.notify.JiraNotifyService;
import com.aip.platform.jira.service.impl.JiraSprintServiceImpl;
import org.junit.jupiter.api.Test;

import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Sprint 生命周期 / 规划 / Backlog 排序 H2 集成测试（任务 6.1 / 6.2 持久化语义）
 *
 * <p>覆盖 spec jira/agile-planning 四个生命周期场景：
 * 启动无日期、同时启动第二个、进行中移入 Issue、关闭时未完成移回 Backlog。</p>
 */
class JiraSprintServiceTest extends JiraAgileH2Base {

    private JiraSprintServiceImpl sprintService() {
        JiraNotifyService notify = new JiraNotifyService(
                session.getMapper(com.aip.platform.jira.mapper.JiraNotificationMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraWatcherMapper.class),
                new MapConfigService(),
                new RecordingMailService());
        com.aip.platform.jira.automation.JiraChangeHistoryService history =
                new com.aip.platform.jira.automation.JiraChangeHistoryService(
                        session.getMapper(com.aip.platform.jira.mapper.JiraChangeHistoryMapper.class),
                        session.getMapper(com.aip.platform.jira.mapper.JiraStatusMapper.class),
                        session.getMapper(com.aip.platform.jira.mapper.JiraEpicMapper.class),
                        session.getMapper(com.aip.platform.jira.mapper.JiraComponentMapper.class),
                        session.getMapper(com.aip.platform.jira.mapper.JiraLabelMapper.class),
                        session.getMapper(com.aip.platform.jira.mapper.JiraSprintMapper.class),
                        session.getMapper(com.aip.platform.jira.mapper.JiraVersionMapper.class),
                        org.mockito.Mockito.mock(com.aip.platform.jira.service.IJiraFieldService.class));
        return new JiraSprintServiceImpl(session.getMapper(JiraSprintMapper.class),
                session.getMapper(JiraIssueMapper.class), projectService, notify, history);
    }

    private JiraIssue issue(Long issueId) {
        return session.getMapper(JiraIssueMapper.class).selectById(issueId);
    }

    private JiraSprint sprint(Long sprintId) {
        return session.getMapper(JiraSprintMapper.class).selectById(sprintId);
    }

    private Long createSprint(String name, String start, String end) {
        JiraSprint sprint = new JiraSprint();
        sprint.setProjectId(1L);
        sprint.setName(name);
        if (start != null) {
            sprint.setStartDate(LocalDate.parse(start));
        }
        if (end != null) {
            sprint.setEndDate(LocalDate.parse(end));
        }
        return sprintService().insertSprint(sprint).getSprintId();
    }

    // ==================== 创建 / 编辑：起止校验 ====================

    @Test
    void createSprintRejectsEndBeforeStart() {
        seedBase();
        BusinessException e = assertThrows(BusinessException.class,
                () -> createSprint("迭代一", "2026-01-10", "2026-01-05"));
        assertEquals("结束日期不能早于开始日期", e.getMessage());
    }

    @Test
    void editSprintRejectsEndBeforeStartAndClosed() throws Exception {
        seedBacklog();
        Long id = createSprint("迭代一", "2026-01-01", "2026-01-10");
        JiraSprint patch = new JiraSprint();
        patch.setSprintId(id);
        patch.setStartDate(LocalDate.parse("2026-01-15"));
        assertEquals("结束日期不能早于开始日期",
                assertThrows(BusinessException.class, () -> sprintService().updateSprint(patch)).getMessage());

        // 已关闭 Sprint 不可编辑（统计固定）
        sprintService().startSprint(id);
        sprintService().closeSprint(id, "BACKLOG");
        JiraSprint rename = new JiraSprint();
        rename.setSprintId(id);
        rename.setName("改名");
        assertEquals("已关闭的 Sprint 不可修改",
                assertThrows(BusinessException.class, () -> sprintService().updateSprint(rename)).getMessage());
    }

    // ==================== 场景 1：启动无日期的 Sprint ====================

    @Test
    void startSprintWithoutDatesRejected() {
        seedBacklog();
        Long id = createSprint("迭代一", null, null);
        BusinessException e = assertThrows(BusinessException.class,
                () -> sprintService().startSprint(id));
        assertEquals("请先设置起止日期", e.getMessage());
    }

    @Test
    void startSprintWithOnlyOneDateRejected() {
        seedBacklog();
        Long id = createSprint("迭代一", "2026-01-01", null);
        assertEquals("请先设置起止日期",
                assertThrows(BusinessException.class, () -> sprintService().startSprint(id)).getMessage());
    }

    // ==================== 场景 2：同时启动第二个 Sprint ====================

    @Test
    void startSecondSprintWhileOneActiveRejected() {
        seedBacklog();
        Long first = createSprint("迭代一", "2026-01-01", "2026-01-10");
        sprintService().startSprint(first);
        Long second = createSprint("迭代二", "2026-02-01", "2026-02-10");
        BusinessException e = assertThrows(BusinessException.class,
                () -> sprintService().startSprint(second));
        assertEquals("已有进行中的 Sprint", e.getMessage());
        assertEquals("PLANNED", sprint(second).getStatus(), "第二个 Sprint 保持未启动");
    }

    // ==================== 场景 3：进行中的 Sprint 移入 Issue ====================

    @Test
    void planIssueIntoActiveSprint() {
        seedBacklog();
        Long sprintId = createSprint("迭代一", "2026-01-01", "2026-01-10");
        sprintService().startSprint(sprintId);
        assertEquals("ACTIVE", sprint(sprintId).getStatus());

        // NRM-7 移入进行中的 Sprint：出现在该 Sprint（sprint_id/sprint_rank 落库）
        sprintService().planIssues(sprintId, List.of(107L), true);
        JiraIssue moved = issue(107L);
        assertEquals(sprintId, moved.getSprintId(), "NRM-7 应属于该 Sprint");
        assertNotNull(moved.getSprintRank(), "移入应追加 sprint_rank");
        assertEquals(1000.0, moved.getSprintRank());

        // Backlog 视图不再包含 NRM-7
        List<JiraIssue> backlog = sprintService().selectBacklog(1L);
        assertEquals(2, backlog.size());
        assertTrue(backlog.stream().noneMatch(i -> i.getIssueId().equals(107L)));
    }

    @Test
    void removeIssueFromActiveSprintRequiresSprintEditPermission() {
        seedBacklog();
        Long sprintId = createSprint("迭代一", "2026-01-01", "2026-01-10");
        sprintService().startSprint(sprintId);
        sprintService().planIssues(sprintId, List.of(107L), true);

        // zhangwei（成员，无 jira:sprint:edit）移出被拒
        loginAs(2L, "zhangwei", false);
        assertEquals("进行中的 Sprint 移出 Issue 需要 Sprint 编辑权限",
                assertThrows(BusinessException.class,
                        () -> sprintService().planIssues(sprintId, List.of(107L), false)).getMessage());
        assertEquals(sprintId, issue(107L).getSprintId(), "被拒后 NRM-7 仍留在 Sprint");

        // admin（超管，含权限）移出成功 → 回 Backlog（backlog_rank 尾部追加）
        loginAs(1L, "admin", true);
        sprintService().planIssues(sprintId, List.of(107L), false);
        assertNull(issue(107L).getSprintId(), "移出后应回 Backlog");
        assertNotNull(issue(107L).getBacklogRank());
    }

    // ==================== 场景 4：关闭时未完成 Issue 移回 Backlog ====================

    @Test
    void closeSprintMovesIncompleteIssuesToBacklog() throws Exception {
        seedBacklog();
        Long sprintId = createSprint("迭代一", "2026-01-01", "2026-01-10");
        sprintService().startSprint(sprintId);
        // 2 个未完成 + 1 个已完成进 Sprint
        sprintService().planIssues(sprintId, List.of(102L, 107L), true);
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("UPDATE jira_issue SET status_id = 12, sprint_rank = 1000.0 WHERE issue_id = 102");
            st.execute("UPDATE jira_issue SET status_id = 13, sprint_rank = 2000.0 WHERE issue_id = 107");
            st.execute("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id,"
                    + " title, reporter_id, priority, sprint_id, sprint_rank, del_flag) VALUES "
                    + "(108, 'NRM-8', 1, 31, 12, '未完成卡', 1, 'MEDIUM', " + sprintId + ", 3000.0, 0)");
        }

        sprintService().closeSprint(sprintId, "BACKLOG");

        JiraSprint closed = sprint(sprintId);
        assertEquals("CLOSED", closed.getStatus(), "Sprint 进入已关闭状态");
        assertNotNull(closed.getClosedAt(), "应记录关闭时间");
        // 2 个未完成（NRM-5? no: 102 与 108）出现在 Backlog；已完成的 NRM-7 留在已关闭 Sprint（统计口径固定）
        assertNull(issue(102L).getSprintId(), "未完成 Issue 应移回 Backlog");
        assertNotNull(issue(102L).getBacklogRank());
        assertNull(issue(108L).getSprintId());
        assertEquals(sprintId, issue(107L).getSprintId(), "已完成 Issue 留在 Sprint");

        List<JiraIssue> backlog = sprintService().selectBacklog(1L);
        assertEquals(3, backlog.size(), "Backlog = 未移动的 NRM-5 + 移回的 NRM-2/NRM-8");
        assertTrue(backlog.stream().anyMatch(i -> i.getIssueId().equals(102L)));
        assertTrue(backlog.stream().anyMatch(i -> i.getIssueId().equals(108L)));

        // 已关闭 Sprint 的 Issue 集合不可变更
        assertEquals("已关闭的 Sprint 不可变更 Issue 集合",
                assertThrows(BusinessException.class,
                        () -> sprintService().planIssues(sprintId, List.of(105L), true)).getMessage());
        assertEquals("已关闭的 Sprint 不可变更 Issue 集合",
                assertThrows(BusinessException.class,
                        () -> sprintService().planIssues(sprintId, List.of(102L), false)).getMessage());
    }

    @Test
    void closeSprintMovesIncompleteToTargetSprint() {
        seedBacklog();
        Long closing = createSprint("迭代一", "2026-01-01", "2026-01-10");
        Long target = createSprint("迭代二", "2026-02-01", "2026-02-10");
        sprintService().startSprint(closing);
        sprintService().planIssues(closing, List.of(102L), true);

        sprintService().closeSprint(closing, String.valueOf(target));
        assertEquals("CLOSED", sprint(closing).getStatus());
        assertEquals(target, issue(102L).getSprintId(), "未完成 Issue 应移入指定 Sprint");
        assertNotNull(issue(102L).getSprintRank(), "移入目标 Sprint 应追加 sprint_rank");
    }

    // ==================== Backlog 排序持久化（spec：拖拽排序持久化） ====================

    @Test
    void backlogReorderPersistsAfterRefresh() {
        seedBacklog();
        // 将 NRM-5 拖到 NRM-2 之前（落点：上一张=null，下一张=NRM-2）
        sprintService().reorderBacklog(105L, null, 102L);
        // 重新加载（模拟刷新页面）仍保持顺序：NRM-5 → NRM-2 → NRM-7
        List<JiraIssue> backlog = sprintService().selectBacklog(1L);
        assertEquals(List.of(105L, 102L, 107L),
                backlog.stream().map(JiraIssue::getIssueId).toList(),
                "NRM-5 应位于 NRM-2 之前且刷新后保持");
    }

    @Test
    void backlogReorderToTailPersists() {
        seedBacklog();
        sprintService().reorderBacklog(102L, 107L, null);
        List<JiraIssue> backlog = sprintService().selectBacklog(1L);
        assertEquals(List.of(105L, 107L, 102L),
                backlog.stream().map(JiraIssue::getIssueId).toList());
    }

    @Test
    void backlogReorderRebalancesWhenGapExhausted() throws Exception {
        seedBacklog();
        // 构造间距耗尽：两张卡 backlog_rank 相差 5e-7
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("UPDATE jira_issue SET backlog_rank = 1000.0 WHERE issue_id = 102");
            st.execute("UPDATE jira_issue SET backlog_rank = 1000.0000005 WHERE issue_id = 105");
            st.execute("UPDATE jira_issue SET backlog_rank = 2000.0 WHERE issue_id = 107");
        }
        // NRM-7 拖到 NRM-2 与 NRM-5 之间 → 触发整段重整为 1000 间隔
        sprintService().reorderBacklog(107L, 102L, 105L);
        List<JiraIssue> backlog = sprintService().selectBacklog(1L);
        assertEquals(List.of(102L, 107L, 105L),
                backlog.stream().map(JiraIssue::getIssueId).toList());
        assertEquals(1000.0, backlog.get(0).getBacklogRank(), 1e-9);
        assertEquals(1500.0, backlog.get(1).getBacklogRank(), 1e-9);
        assertEquals(2000.0, backlog.get(2).getBacklogRank(), 1e-9);
    }

    @Test
    void backlogReorderRejectsIssueInSprint() {
        seedBacklog();
        Long sprintId = createSprint("迭代一", "2026-01-01", "2026-01-10");
        sprintService().planIssues(sprintId, List.of(107L), true);
        assertEquals("该 Issue 不在 Backlog 中",
                assertThrows(BusinessException.class,
                        () -> sprintService().reorderBacklog(107L, 102L, 105L)).getMessage());
    }
}
