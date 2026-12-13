package com.aip.platform.jira.agile;

import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.board.JiraBoardService;
import com.aip.platform.jira.entity.JiraBoard;
import com.aip.platform.jira.entity.JiraBoardColumn;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.mapper.JiraBoardColumnMapper;
import com.aip.platform.jira.mapper.JiraBoardMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.service.IJiraIssueService;
import com.aip.platform.jira.vo.JiraBoardQuery;
import com.aip.platform.jira.vo.JiraEpicStatVO;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.sql.Statement;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 看板 H2 集成测试（任务 6.3）：列配置 / WIP 上限 / 数据聚合 / 拖拽转迁与列内排序 / Epic 统计
 */
class JiraBoardServiceTest extends JiraAgileH2Base {

    private JiraBoardService boardService() {
        // 模拟 Issue 更新链路（任务组 7 转迁校验接入点）：状态变更真实落库
        JiraIssueMapper issueMapper = session.getMapper(JiraIssueMapper.class);
        IJiraIssueService issueService = Mockito.mock(IJiraIssueService.class);
        Mockito.when(issueService.updateIssue(Mockito.any())).thenAnswer(inv -> {
            JiraIssue patch = inv.getArgument(0);
            return issueMapper.updateById(patch);
        });
        return new JiraBoardService(session.getMapper(JiraBoardMapper.class),
                session.getMapper(JiraBoardColumnMapper.class), issueMapper,
                session.getMapper(com.aip.platform.jira.mapper.JiraSprintMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraStatusMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraEpicMapper.class),
                projectService, issueService);
    }

    private Long createSprint(String name, String status) throws Exception {
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO jira_sprint (sprint_id, project_id, name, status, start_date, end_date,"
                    + " del_flag) VALUES (50, 1, '" + name + "', '" + status + "', '2026-01-01',"
                    + " '2026-01-10', 0)");
        }
        return 50L;
    }

    /** Sprint 50 + 三张卡（NRM-1 待办 / NRM-2 进行中 / NRM-3 完成），sprint_rank 依次 1000/2000/3000 */
    private void seedSprintBoard() throws Exception {
        seedBase();
        createSprint("迭代一", "ACTIVE");
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id,"
                    + " title, assignee_id, assignee_name, reporter_id, priority, sprint_id, sprint_rank,"
                    + " del_flag) VALUES "
                    + "(101, 'NRM-1', 1, 31, 11, '登录接口联调', 2, '张伟', 1, 'HIGH', 50, 1000.0, 0),"
                    + "(102, 'NRM-2', 1, 32, 12, '登录页 500 报错', 3, '李四', 1, 'LOW', 50, 2000.0, 0),"
                    + "(103, 'NRM-3', 1, 31, 13, '首页改版', NULL, NULL, 1, 'MEDIUM', 50, 3000.0, 0)");
        }
    }

    private Long createScrumBoard() {
        JiraBoard board = new JiraBoard();
        board.setProjectId(1L);
        board.setName("NRM 看板");
        board.setType("SCRUM");
        return boardService().createBoard(board).getBoardId();
    }

    // ==================== 看板定义：列与状态一一映射 ====================

    @Test
    void createBoardAutoGeneratesColumnsFromStatuses() {
        seedBase();
        Long boardId = createScrumBoard();
        List<JiraBoardColumn> columns = session.getMapper(JiraBoardColumnMapper.class)
                .selectColumnsByBoardId(boardId);
        assertEquals(3, columns.size(), "列与项目状态一一映射");
        assertEquals("待办", columns.get(0).getName());
        assertEquals("进行中", columns.get(1).getName());
        assertEquals("完成", columns.get(2).getName());
        assertEquals(11L, columns.get(0).getStatusId());
    }

    @Test
    void duplicateStatusMappingRejected() {
        seedBase();
        Long boardId = createScrumBoard();
        JiraBoardColumn column = new JiraBoardColumn();
        column.setBoardId(boardId);
        column.setStatusId(11L);
        column.setName("再来一列");
        assertEquals("该状态已映射到看板列（列与状态一一对应）",
                assertThrows(BusinessException.class, () -> boardService().insertColumn(column)).getMessage());
    }

    @Test
    void columnWipLimitValidated() {
        seedBase();
        Long boardId = createScrumBoard();
        List<JiraBoardColumn> columns = session.getMapper(JiraBoardColumnMapper.class)
                .selectColumnsByBoardId(boardId);
        JiraBoardColumn patch = new JiraBoardColumn();
        patch.setColumnId(columns.get(0).getColumnId());
        patch.setWipLimit(0);
        assertEquals("WIP 上限必须为正整数",
                assertThrows(BusinessException.class, () -> boardService().updateColumn(patch)).getMessage());
    }

    // ==================== 数据聚合：列分组 / rank 排序 / WIP 超限 ====================

    @Test
    @SuppressWarnings("unchecked")
    void boardDataGroupsCardsByColumnWithRankOrder() throws Exception {
        seedSprintBoard();
        Long boardId = createScrumBoard();

        Map<String, Object> data = boardService().loadBoardData(boardId, new JiraBoardQuery());
        List<JiraBoardColumn> columns = (List<JiraBoardColumn>) data.get("columns");
        List<JiraIssue> cards = (List<JiraIssue>) data.get("cards");
        assertEquals(3, cards.size());
        assertEquals(1, columns.get(0).getCardCount(), "待办列 1 张卡");
        assertEquals(1, columns.get(1).getCardCount());
        assertFalse(Boolean.TRUE.equals(columns.get(0).getOverWip()), "未设上限不超限");
        assertEquals("ACTIVE", ((com.aip.platform.jira.entity.JiraSprint) data.get("sprint")).getStatus(),
                "Scrum 看板默认展示进行中的 Sprint");
    }

    @Test
    @SuppressWarnings("unchecked")
    void boardDataMarksOverWipWithoutBlocking() throws Exception {
        seedSprintBoard();
        Long boardId = createScrumBoard();
        // "进行中"列设置上限 1，但该列已有 1 张卡 → 拖入第 2 张后列应标记超限（允许放置）
        JiraBoardColumn patch = new JiraBoardColumn();
        List<JiraBoardColumn> columns = session.getMapper(JiraBoardColumnMapper.class)
                .selectColumnsByBoardId(boardId);
        JiraBoardColumn doing = columns.get(1);
        patch.setColumnId(doing.getColumnId());
        patch.setWipLimit(1);
        boardService().updateColumn(patch);

        // 再建一张进行中的卡（直接造数据，等效第 4 张卡拖入后状态）
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id,"
                    + " title, reporter_id, priority, sprint_id, sprint_rank, del_flag) VALUES "
                    + "(104, 'NRM-4', 1, 32, 12, '第二张进行中', 1, 'MEDIUM', 50, 4000.0, 0)");
        }
        Map<String, Object> data = boardService().loadBoardData(boardId, new JiraBoardQuery());
        List<JiraBoardColumn> updated = (List<JiraBoardColumn>) data.get("columns");
        assertEquals(2, updated.get(1).getCardCount());
        assertTrue(Boolean.TRUE.equals(updated.get(1).getOverWip()), "超 WIP 上限应给出告警标记");
    }

    @Test
    @SuppressWarnings("unchecked")
    void boardDataQuickFilterOnlyMine() throws Exception {
        seedSprintBoard();
        Long boardId = createScrumBoard();
        JiraBoardQuery q = new JiraBoardQuery();
        q.setAssigneeId(3L); // lisi（仅 NRM-2）
        Map<String, Object> data = boardService().loadBoardData(boardId, q);
        List<JiraIssue> cards = (List<JiraIssue>) data.get("cards");
        assertEquals(1, cards.size());
        assertEquals("NRM-2", cards.get(0).getIssueNo());
    }

    // ==================== 拖拽：跨列转迁 + 列内排序持久化 ====================

    @Test
    void moveCardAcrossColumnsTransitionsAndKeepsCardInTargetColumn() throws Exception {
        seedSprintBoard();
        Long boardId = createScrumBoard();
        List<JiraBoardColumn> columns = session.getMapper(JiraBoardColumnMapper.class)
                .selectColumnsByBoardId(boardId);
        JiraBoardColumn doing = columns.get(1);

        // NRM-1 从待办拖到进行中（列内唯一卡 → 落点为列首）
        boardService().moveCard(101L, doing.getColumnId(), null, null);

        JiraIssue moved = session.getMapper(JiraIssueMapper.class).selectById(101L);
        assertEquals(12L, moved.getStatusId(), "跨列拖拽应触发状态转迁");
        assertNotNull(moved.getSprintRank());
        // 看板数据：NRM-1 出现在目标列
        Map<String, Object> data = boardService().loadBoardData(boardId, new JiraBoardQuery());
        List<JiraIssue> cards = (List<JiraIssue>) data.get("cards");
        assertTrue(cards.stream().filter(c -> c.getIssueId().equals(101L))
                .allMatch(c -> c.getStatusId().equals(12L)));
    }

    @Test
    void moveCardTransitionRejectedRollsBack() throws Exception {
        seedSprintBoard();
        Long boardId = createScrumBoard();
        List<JiraBoardColumn> columns = session.getMapper(JiraBoardColumnMapper.class)
                .selectColumnsByBoardId(boardId);
        JiraBoardColumn done = columns.get(2);

        // 模拟任务组 7 的转迁校验拒绝（updateIssue 抛业务异常）→ 整体回滚、卡片留在原列
        JiraIssueMapper issueMapper = session.getMapper(JiraIssueMapper.class);
        com.aip.platform.jira.service.IJiraIssueService issueService =
                Mockito.mock(com.aip.platform.jira.service.IJiraIssueService.class);
        Mockito.when(issueService.updateIssue(Mockito.any()))
                .thenThrow(new BusinessException("转迁被拒：待办 → 完成 不被允许"));
        JiraBoardService service = new JiraBoardService(
                session.getMapper(JiraBoardMapper.class),
                session.getMapper(JiraBoardColumnMapper.class), issueMapper,
                session.getMapper(com.aip.platform.jira.mapper.JiraSprintMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraStatusMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraEpicMapper.class),
                projectService, issueService);
        assertEquals("转迁被拒：待办 → 完成 不被允许",
                assertThrows(BusinessException.class,
                        () -> service.moveCard(101L, done.getColumnId(), null, null)).getMessage());

        JiraIssue issue = issueMapper.selectById(101L);
        assertEquals(11L, issue.getStatusId(), "转迁被拒后卡片应留在原列");
        assertEquals(1000.0, issue.getSprintRank(), "排序键不应被改动");
    }

    @Test
    void columnReorderPersistsAfterRefresh() throws Exception {
        seedSprintBoard();
        Long boardId = createScrumBoard();
        // 待办列再放两张卡：NRM-4(2000) / NRM-5(3000)
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id,"
                    + " title, reporter_id, priority, sprint_id, sprint_rank, del_flag) VALUES "
                    + "(104, 'NRM-4', 1, 32, 11, '待办卡 2', 1, 'MEDIUM', 50, 2000.0, 0),"
                    + "(105, 'NRM-5', 1, 32, 11, '待办卡 3', 1, 'MEDIUM', 50, 3000.0, 0)");
        }
        List<JiraBoardColumn> columns = session.getMapper(JiraBoardColumnMapper.class)
                .selectColumnsByBoardId(boardId);
        JiraBoardColumn todo = columns.get(0);

        // 同列把 NRM-5 拖到 NRM-1（列首）之前
        boardService().moveCard(105L, todo.getColumnId(), null, 101L);

        // 重新聚合（模拟刷新）：NRM-5 仍为该列首位
        Map<String, Object> data = boardService().loadBoardData(boardId, new JiraBoardQuery());
        @SuppressWarnings("unchecked")
        List<JiraIssue> cards = (List<JiraIssue>) data.get("cards");
        List<JiraIssue> todoCards = cards.stream()
                .filter(c -> c.getStatusId().equals(11L))
                .sorted(java.util.Comparator.comparing(JiraIssue::getSprintRank))
                .toList();
        assertEquals(List.of(105L, 101L, 104L),
                todoCards.stream().map(JiraIssue::getIssueId).toList(),
                "列内排序持久化且刷新后保持");
    }

    @Test
    void columnReorderRebalancesExhaustedGap() throws Exception {
        seedSprintBoard();
        Long boardId = createScrumBoard();
        // 待办列：NRM-1(1000) 与 NRM-4(1000.0000005) 间距 < 1e-6；NRM-5 在 2000
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id,"
                    + " title, reporter_id, priority, sprint_id, sprint_rank, del_flag) VALUES "
                    + "(104, 'NRM-4', 1, 32, 11, '待办卡 2', 1, 'MEDIUM', 50, 1000.0000005, 0),"
                    + "(105, 'NRM-5', 1, 32, 11, '待办卡 3', 1, 'MEDIUM', 50, 2000.0, 0)");
        }
        List<JiraBoardColumn> columns = session.getMapper(JiraBoardColumnMapper.class)
                .selectColumnsByBoardId(boardId);
        JiraBoardColumn todo = columns.get(0);
        // 把 NRM-5 拖到 NRM-1 与 NRM-4 之间 → 间距耗尽触发整段重整为 1000 间隔
        boardService().moveCard(105L, todo.getColumnId(), 101L, 104L);
        Map<String, Object> data = boardService().loadBoardData(boardId, new JiraBoardQuery());
        @SuppressWarnings("unchecked")
        List<JiraIssue> cards = (List<JiraIssue>) data.get("cards");
        List<JiraIssue> todoCards = cards.stream()
                .filter(c -> c.getStatusId().equals(11L))
                .sorted(java.util.Comparator.comparing(JiraIssue::getSprintRank))
                .toList();
        assertEquals(List.of(101L, 105L, 104L),
                todoCards.stream().map(JiraIssue::getIssueId).toList());
        assertEquals(1000.0, todoCards.get(0).getSprintRank(), 1e-9, "重整后整段 1000 间隔");
        assertEquals(1500.0, todoCards.get(1).getSprintRank(), 1e-9);
        assertEquals(2000.0, todoCards.get(2).getSprintRank(), 1e-9);
    }

    // ==================== Epic 面板统计 ====================

    @Test
    void epicStatGroupsAndComputesDoneRate() throws Exception {
        seedBase();
        try (Statement st = dataSource.getConnection().createStatement()) {
            st.execute("INSERT INTO jira_epic (epic_id, project_id, name, color, status, done, del_flag) "
                    + "VALUES (61, 1, '支付域', '#409eff', 'OPEN', 0, 0)");
            // 支付域：10 个 Issue，4 个已完成 → 完成度 40%；另 1 个无 Epic
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i <= 10; i++) {
                long status = i <= 4 ? 13L : 11L;
                if (i > 1) {
                    sb.append(",");
                }
                sb.append("(1" + i + "0, 'NRM-" + i + "0', 1, 31, " + status + ", '支付域 Issue " + i
                        + "', 1, 'MEDIUM', 61, NULL, 0)");
            }
            sb.append(",(199, 'NRM-19', 1, 31, 11, '无 Epic 卡', 1, 'MEDIUM', NULL, NULL, 0)");
            st.execute("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id,"
                    + " title, reporter_id, priority, epic_id, sprint_id, del_flag) VALUES " + sb);
        }
        List<JiraEpicStatVO> stat = boardService().epicStat(1L);
        assertEquals(2, stat.size(), "Epic 分组 + 无 Epic 分组");
        JiraEpicStatVO pay = stat.get(0);
        assertEquals("支付域", pay.getName());
        assertEquals(10, pay.getTotal());
        assertEquals(4, pay.getDone());
        assertEquals(40, pay.getDoneRate(), "10 个中 4 个完成 → 完成度 40%");
        JiraEpicStatVO none = stat.get(1);
        assertEquals("无 Epic", none.getName());
        assertEquals(1, none.getTotal());
        assertEquals(0, none.getDone());
        assertNull(none.getEpicId());
    }
}
