package com.aip.platform.jira.report;

import com.aip.platform.common.BusinessException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 统计接口 H2 集成测试（任务 10.1/10.5，spec reporting）
 *
 * <p>覆盖：仪表盘四图数字口径、删除 Issue 不计入、燃尽图（进行中 + 关闭后固定）、
 * 速度图（平均线 + 少于 2 个占位）、累计流图（按日回放 + 时间范围切换）、数据权限。</p>
 */
class JiraReportServiceTest extends JiraReportH2Base {

    private final LocalDate today = LocalDate.now();

    // ==================== 仪表盘 ====================

    /** 五条 Issue：待办 2 / 进行中 1 / 完成 2，验证四图逐项数字口径（spec 状态分布场景） */
    @Test
    void dashboardCategoryAssigneePriorityTrend() {
        seedIssues();
        Map<String, Object> data = reportService().dashboard(1L, today.minusDays(2).toString(), today.toString());

        assertEquals(5L, ((Number) data.get("total")).longValue());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> category = (List<Map<String, Object>>) data.get("category");
        assertEquals(3, category.size());
        assertEquals(2L, valueOf(category, "TODO"));
        assertEquals(1L, valueOf(category, "DOING"));
        assertEquals(2L, valueOf(category, "DONE"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> byAssignee = (List<Map<String, Object>>) data.get("byAssignee");
        assertEquals(2L, byAssignee.stream().filter(r -> "张伟".equals(r.get("name")))
                .mapToLong(r -> ((Number) r.get("value")).longValue()).sum());
        assertEquals(2L, byAssignee.stream().filter(r -> "李四".equals(r.get("name")))
                .mapToLong(r -> ((Number) r.get("value")).longValue()).sum());
        assertEquals(1L, byAssignee.stream().filter(r -> "未指派".equals(r.get("name")))
                .mapToLong(r -> ((Number) r.get("value")).longValue()).sum());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> byPriority = (List<Map<String, Object>>) data.get("byPriority");
        assertEquals(1L, byPriority.stream().filter(r -> "HIGHEST".equals(r.get("name")))
                .mapToLong(r -> ((Number) r.get("value")).longValue()).sum());
        assertEquals(2L, byPriority.stream().filter(r -> "MEDIUM".equals(r.get("name")))
                .mapToLong(r -> ((Number) r.get("value")).longValue()).sum());

        @SuppressWarnings("unchecked")
        Map<String, Object> trend = (Map<String, Object>) data.get("trend");
        @SuppressWarnings("unchecked")
        List<Number> created = (List<Number>) trend.get("created");
        @SuppressWarnings("unchecked")
        List<Number> done = (List<Number>) trend.get("done");
        assertEquals(3, created.size());
        assertEquals(1L, created.get(0).longValue()); // t-2
        assertEquals(2L, created.get(1).longValue()); // t-1
        assertEquals(2L, created.get(2).longValue()); // t-0
        assertEquals(0L, done.get(0).longValue());
        assertEquals(0L, done.get(1).longValue());
        assertEquals(2L, done.get(2).longValue()); // 两条完成留痕都在 t-0
    }

    /** 删除后图表刷新：总数与状态分布同步减少（spec 数据一致性场景） */
    @Test
    void dashboardExcludesDeletedIssues() {
        seedIssues();
        exec("UPDATE jira_issue SET del_flag = 2 WHERE issue_id = 102");
        Map<String, Object> data = reportService().dashboard(1L, null, null);
        assertEquals(4L, ((Number) data.get("total")).longValue());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> category = (List<Map<String, Object>>) data.get("category");
        assertEquals(0L, valueOf(category, "DOING"));
        assertEquals(2L, valueOf(category, "TODO"));
        assertEquals(2L, valueOf(category, "DONE"));
    }

    /** 数据权限：非成员仅统计被指派给自己的 Issue */
    @Test
    void dashboardRespectsDataPermission() {
        seedIssues();
        loginAs(3L, "lisi", false);
        Map<String, Object> data = reportService().dashboard(1L, null, null);
        assertEquals(2L, ((Number) data.get("total")).longValue());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> byAssignee = (List<Map<String, Object>>) data.get("byAssignee");
        assertEquals(1, byAssignee.size());
        assertEquals("李四", byAssignee.get(0).get("name"));
        assertEquals(2L, ((Number) byAssignee.get(0).get("value")).longValue());
    }

    // ==================== 燃尽图 ====================

    /** 进行中 Sprint：4 个 Issue、2 个完成（t-3 / t-1），实际线与理想线逐日核对 */
    @Test
    void burndownActiveSprintCountMetric() {
        seedActiveSprint();
        Map<String, Object> data = reportService().burndown(501L, "COUNT", false);

        @SuppressWarnings("unchecked")
        List<String> dates = (List<String>) data.get("dates");
        assertEquals(today.minusDays(5).toString(), dates.get(0));
        assertEquals(today.toString(), dates.get(dates.size() - 1));
        assertEquals(6, dates.size());

        @SuppressWarnings("unchecked")
        List<Number> actual = (List<Number>) data.get("actual");
        assertEquals(List.of(4L, 4L, 3L, 3L, 2L, 2L), numbers(actual));

        @SuppressWarnings("unchecked")
        List<Number> ideal = (List<Number>) data.get("ideal");
        assertEquals(4.0, ideal.get(0).doubleValue());
        assertEquals(0.0, ideal.get(ideal.size() - 1).doubleValue());
        // 线性递减：相邻差恒定
        double step = ideal.get(0).doubleValue() - ideal.get(1).doubleValue();
        for (int i = 1; i < ideal.size() - 1; i++) {
            assertEquals(step, ideal.get(i).doubleValue() - ideal.get(i + 1).doubleValue(), 1e-6);
        }
        assertEquals(4.0, ((Number) data.get("total")).doubleValue());
    }

    /** 工时口径：剩余工作量 = 预估工时合计（18 → 13 → 10） */
    @Test
    void burndownHoursMetric() {
        seedActiveSprint();
        Map<String, Object> data = reportService().burndown(501L, "HOURS", false);
        @SuppressWarnings("unchecked")
        List<Number> actual = (List<Number>) data.get("actual");
        assertEquals(List.of(18.0, 18.0, 13.0, 13.0, 10.0, 10.0), doubles(actual));
        assertEquals("HOURS", data.get("metric"));
    }

    /** 已关闭 Sprint：时间轴截至结束日固定不变，移出 Issue 凭「Sprint」留痕回放（spec：关闭后图固定） */
    @Test
    void burndownClosedSprintFixed() {
        seedClosedSprint();
        Map<String, Object> first = reportService().burndown(502L, "COUNT", false);
        Map<String, Object> second = reportService().burndown(502L, "COUNT", false);
        assertEquals(first, second, "关闭后的燃尽图必须固定不变");

        @SuppressWarnings("unchecked")
        List<String> dates = (List<String>) first.get("dates");
        assertEquals(today.minusDays(10).toString(), dates.get(0));
        assertEquals(today.minusDays(4).toString(), dates.get(dates.size() - 1),
                "关闭后的时间轴不得延伸到今天");
        assertEquals(7, dates.size());

        @SuppressWarnings("unchecked")
        List<Number> actual = (List<Number>) first.get("actual");
        // t-10 仅 301/302 在 Sprint（303/304 于 t-9 规划进入）；t-5 完成 1 条 → 3；
        // t-4 完成 1 条 + 未完成 2 条移出 → 0
        assertEquals(List.of(2L, 4L, 4L, 4L, 4L, 3L, 0L), numbers(actual));
    }

    /** 未启动 Sprint 无燃尽图数据 */
    @Test
    void burndownPlannedSprintRejected() {
        exec("INSERT INTO jira_sprint (sprint_id, project_id, name, start_date, end_date, status, del_flag) "
                + "VALUES (503, 1, 'S3', '" + today.minusDays(1) + "', '" + today.plusDays(6) + "', 'PLANNED', 0)");
        assertThrows(BusinessException.class, () -> reportService().burndown(503L, "COUNT", false));
    }

    // ==================== 速度图 ====================

    /** 近 3 个 Sprint 完成 2/3/5，平均 3.3（spec 平局速度场景的数字口径） */
    @Test
    void velocityAverageLine() {
        seedVelocitySprints();
        Map<String, Object> data = reportService().velocity(1L, null, "COUNT");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> sprints = (List<Map<String, Object>>) data.get("sprints");
        assertEquals(3, sprints.size());
        // 按 closedAt 倒序：SC(5) → SB(3) → SA(2)
        assertEquals(5, ((Number) sprints.get(0).get("value")).intValue());
        assertEquals(3, ((Number) sprints.get(1).get("value")).intValue());
        assertEquals(2, ((Number) sprints.get(2).get("value")).intValue());
        assertEquals(3.3, ((Number) data.get("average")).doubleValue());
        assertEquals(Boolean.TRUE, data.get("enough"));
    }

    /** 少于 2 个已关闭 Sprint：enough=false（前端显示占位提示） */
    @Test
    void velocityPlaceholderWhenFewerThanTwo() {
        seedVelocitySprints();
        exec("DELETE FROM jira_sprint WHERE sprint_id IN (512, 513)");
        Map<String, Object> data = reportService().velocity(1L, null, "COUNT");
        assertEquals(Boolean.FALSE, data.get("enough"));
        @SuppressWarnings("unchecked")
        List<?> sprints = (List<?>) data.get("sprints");
        assertEquals(1, sprints.size());
    }

    // ==================== 累计流图 ====================

    /** 按日回放：t-3 建 A（TODO），t-2 建 B + A 转进行中，t-1 A 完成 */
    @Test
    void cumulativeDailyReplayAndRangeSwitch() {
        seedCumulative();
        Map<String, Object> data = reportService().cumulative(1L,
                today.minusDays(3).toString(), today.minusDays(1).toString());
        @SuppressWarnings("unchecked")
        List<String> dates = (List<String>) data.get("dates");
        assertEquals(3, dates.size());

        assertEquals(List.of(1L, 1L, 1L), longs(data.get("TODO")));
        assertEquals(List.of(0L, 1L, 0L), longs(data.get("DOING")));
        assertEquals(List.of(0L, 0L, 1L), longs(data.get("DONE")));

        // 切换时间范围（近 30 → 近 90 的等价缩窗场景）：横轴扩展、各层数据重算
        Map<String, Object> wider = reportService().cumulative(1L,
                today.minusDays(4).toString(), today.minusDays(1).toString());
        @SuppressWarnings("unchecked")
        List<String> widerDates = (List<String>) wider.get("dates");
        assertEquals(4, widerDates.size());
        assertEquals(List.of(0L, 1L, 1L, 1L), longs(wider.get("TODO")));
        assertEquals(List.of(0L, 0L, 1L, 0L), longs(wider.get("DOING")));
        assertEquals(List.of(0L, 0L, 0L, 1L), longs(wider.get("DONE")));
    }

    /** 删除 Issue 后按日回放不计入（spec 数据一致性场景）：删除 B 后仅剩 A 的回放轨迹 */
    @Test
    void cumulativeExcludesDeletedIssue() {
        seedCumulative();
        exec("UPDATE jira_issue SET del_flag = 2 WHERE issue_id = 602");
        Map<String, Object> data = reportService().cumulative(1L,
                today.minusDays(3).toString(), today.minusDays(1).toString());
        assertEquals(List.of(1L, 0L, 0L), longs(data.get("TODO")));
        assertEquals(List.of(0L, 1L, 0L), longs(data.get("DOING")));
        assertEquals(List.of(0L, 0L, 1L), longs(data.get("DONE")));
    }

    // ==================== 种子数据 ====================

    private void seedIssues() {
        issue(101, "NRM-1", 11, 2L, "张伟", "HIGH", today.minusDays(2) + " 09:00:00", null, null);
        issue(102, "NRM-2", 12, 3L, "李四", "MEDIUM", today.minusDays(1) + " 09:00:00", null, null);
        issue(103, "NRM-3", 13, 2L, "张伟", "LOW", today.minusDays(1) + " 10:00:00", null, null);
        issue(104, "NRM-4", 13, null, null, "HIGHEST", today + " 08:00:00", null, null);
        issue(105, "NRM-5", 11, 3L, "李四", "MEDIUM", today + " 09:00:00", null, null);
        statusEvent(103, "待办", "进行中", today.minusDays(1) + " 14:00:00");
        statusEvent(103, "进行中", "完成", today + " 10:00:00");
        statusEvent(104, "待办", "完成", today + " 11:00:00");
    }

    private void seedActiveSprint() {
        exec("INSERT INTO jira_sprint (sprint_id, project_id, name, start_date, end_date, status, del_flag) "
                + "VALUES (501, 1, 'S1', '" + today.minusDays(5) + "', '" + today.plusDays(7) + "', 'ACTIVE', 0)");
        issue(201, "NRM-11", 13, 2L, "张伟", "MEDIUM", today.minusDays(10) + " 09:00:00", 501L, "5");
        issue(202, "NRM-12", 13, 3L, "李四", "LOW", today.minusDays(10) + " 09:30:00", 501L, "3");
        issue(203, "NRM-13", 11, null, null, "HIGH", today.minusDays(10) + " 10:00:00", 501L, "8");
        issue(204, "NRM-14", 12, 2L, "张伟", "MEDIUM", today.minusDays(10) + " 11:00:00", 501L, "2");
        statusEvent(201, "待办", "完成", today.minusDays(3) + " 10:00:00");
        statusEvent(202, "待办", "完成", today.minusDays(1) + " 10:00:00");
        statusEvent(204, "待办", "进行中", today.minusDays(4) + " 10:00:00");
    }

    private void seedClosedSprint() {
        exec("INSERT INTO jira_sprint (sprint_id, project_id, name, start_date, end_date, status, closed_at, del_flag) "
                + "VALUES (502, 1, 'S2', '" + today.minusDays(10) + "', '" + today.minusDays(4) + "', "
                + "'CLOSED', '" + today.minusDays(4) + " 18:00:00', 0)");
        // 完成项仍留在 Sprint
        issue(301, "NRM-21", 13, 2L, "张伟", "MEDIUM", today.minusDays(15) + " 09:00:00", 502L, "5");
        issue(302, "NRM-22", 13, 3L, "李四", "LOW", today.minusDays(15) + " 09:30:00", 502L, "3");
        statusEvent(301, "待办", "完成", today.minusDays(5) + " 10:00:00");
        statusEvent(302, "待办", "完成", today.minusDays(4) + " 10:00:00");
        // 未完成项关闭时移回 Backlog（凭「Sprint」留痕回放成员区间）
        issue(303, "NRM-23", 11, null, null, "HIGH", today.minusDays(15) + " 10:00:00", null, "8");
        issue(304, "NRM-24", 12, 2L, "张伟", "MEDIUM", today.minusDays(15) + " 11:00:00", null, "2");
        sprintEvent(303, null, "S2", today.minusDays(9) + " 10:00:00");
        sprintEvent(304, null, "S2", today.minusDays(9) + " 10:00:00");
        sprintEvent(303, "S2", "Backlog", today.minusDays(4) + " 18:00:00");
        sprintEvent(304, "S2", "Backlog", today.minusDays(4) + " 18:00:00");
        statusEvent(304, "待办", "进行中", today.minusDays(8) + " 10:00:00");
    }

    private void seedVelocitySprints() {
        exec("INSERT INTO jira_sprint (sprint_id, project_id, name, start_date, end_date, status, closed_at, del_flag) VALUES "
                + "(511, 1, 'SA', '" + today.minusDays(30) + "', '" + today.minusDays(6) + "', 'CLOSED', '"
                + today.minusDays(6) + " 18:00:00', 0),"
                + "(512, 1, 'SB', '" + today.minusDays(5) + "', '" + today.minusDays(2) + "', 'CLOSED', '"
                + today.minusDays(2) + " 18:00:00', 0),"
                + "(513, 1, 'SC', '" + today.minusDays(1) + "', '" + today.minusDays(1) + "', 'CLOSED', '"
                + today.minusDays(1) + " 18:00:00', 0)");
        // SA：2 个完成留内 + 1 个未完成移出
        issue(401, "NRM-31", 13, 2L, "张伟", "MEDIUM", today.minusDays(30) + " 09:00:00", 511L, "3");
        issue(402, "NRM-32", 13, 3L, "李四", "LOW", today.minusDays(30) + " 10:00:00", 511L, "3");
        statusEvent(401, "待办", "完成", today.minusDays(7) + " 10:00:00");
        statusEvent(402, "待办", "完成", today.minusDays(8) + " 10:00:00");
        issue(403, "NRM-33", 11, null, null, "HIGH", today.minusDays(30) + " 11:00:00", null, "5");
        sprintEvent(403, null, "SA", today.minusDays(29) + " 10:00:00");
        sprintEvent(403, "SA", "Backlog", today.minusDays(6) + " 18:00:00");
        // SB：3 个完成
        for (int i = 0; i < 3; i++) {
            long id = 404 + i;
            issue(id, "NRM-3" + (4 + i), 13, 2L, "张伟", "MEDIUM",
                    today.minusDays(5) + " 09:00:00", 512L, "2");
            statusEvent(id, "待办", "完成", today.minusDays(3) + " 10:00:00");
        }
        // SC：5 个完成
        for (int i = 0; i < 5; i++) {
            long id = 407 + i;
            issue(id, "NRM-3" + (7 + i), 13, 3L, "李四", "HIGH",
                    today.minusDays(1) + " 09:00:00", 513L, "1");
            statusEvent(id, "待办", "完成", today.minusDays(1) + " 16:00:00");
        }
    }

    private void seedCumulative() {
        issue(601, "NRM-41", 13, 2L, "张伟", "MEDIUM", today.minusDays(3) + " 09:00:00", null, "5");
        issue(602, "NRM-42", 11, null, null, "LOW", today.minusDays(2) + " 09:00:00", null, null);
        statusEvent(601, "待办", "进行中", today.minusDays(2) + " 10:00:00");
        statusEvent(601, "进行中", "完成", today.minusDays(1) + " 10:00:00");
    }

    /** Issue 种子：status 11 待办 / 12 进行中 / 13 完成 */
    private void issue(long issueId, String issueNo, int statusId, Long assigneeId, String assigneeName,
                       String priority, String createTime, Long sprintId, String estimateHours) {
        exec("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id, title,"
                + " assignee_id, assignee_name, reporter_id, priority, sprint_id, estimate_hours, remaining_hours,"
                + " create_time, del_flag) VALUES ("
                + issueId + ", '" + issueNo + "', 1, 31, " + statusId + ", '" + issueNo + " 标题', "
                + (assigneeId == null ? "NULL" : assigneeId) + ", "
                + (assigneeName == null ? "NULL" : "'" + assigneeName + "'") + ", 1, '" + priority + "', "
                + (sprintId == null ? "NULL" : sprintId) + ", "
                + (estimateHours == null ? "NULL" : estimateHours) + ", "
                + (estimateHours == null ? "NULL" : estimateHours) + ", "
                + "'" + createTime + "', 0)");
    }

    /** 「状态」留痕（时间正序回放的事件源） */
    private void statusEvent(long issueId, String oldStatus, String newStatus, String time) {
        exec("INSERT INTO jira_change_history (issue_id, field_name, old_value, new_value, operator, source,"
                + " create_time, del_flag) VALUES ("
                + issueId + ", '状态', '" + oldStatus + "', '" + newStatus + "', 'admin', 'LIST', '"
                + time + "', 0)");
    }

    /** 「Sprint」留痕（成员区间回放的事件源） */
    private void sprintEvent(long issueId, String oldSprint, String newSprint, String time) {
        exec("INSERT INTO jira_change_history (issue_id, field_name, old_value, new_value, operator, source,"
                + " create_time, del_flag) VALUES ("
                + issueId + ", 'Sprint', " + (oldSprint == null ? "NULL" : "'" + oldSprint + "'") + ", '"
                + newSprint + "', 'admin', 'LIST', '" + time + "', 0)");
    }

    // ==================== 断言辅助 ====================

    private static long valueOf(List<Map<String, Object>> rows, String category) {
        return rows.stream().filter(r -> category.equals(r.get("category")))
                .mapToLong(r -> ((Number) r.get("value")).longValue()).sum();
    }

    private static List<Long> numbers(List<Number> raw) {
        return raw.stream().map(Number::longValue).collect(java.util.stream.Collectors.toList());
    }

    private static List<Double> doubles(List<Number> raw) {
        return raw.stream().map(Number::doubleValue).collect(java.util.stream.Collectors.toList());
    }

    @SuppressWarnings("unchecked")
    private static List<Long> longs(Object raw) {
        return ((List<Number>) raw).stream().map(Number::longValue)
                .collect(java.util.stream.Collectors.toList());
    }
}
