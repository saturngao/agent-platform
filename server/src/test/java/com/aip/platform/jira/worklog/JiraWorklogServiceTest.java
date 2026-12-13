package com.aip.platform.jira.worklog;

import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.automation.JiraChangeHistoryService;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraWorklog;
import com.aip.platform.jira.vo.JiraWorklogQuery;
import com.aip.platform.work.entity.WorkLog;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工时与 work 桥接测试（任务组 9，spec jira/time-tracking + jira/work-integration）
 *
 * <p>覆盖：剩余工时扣减（含下限 0 与编辑差额）、工时汇总（删除不计入）、
 * 同步开关边界（登记即同步 / 修改不反向改日志 / 关闭期间不补同步）、
 * Issue 关联 work_task（单关联上限、摘要展示）、预估工时留痕。</p>
 */
class JiraWorklogServiceTest extends JiraWorklogH2Base {

    private static final BigDecimal TWO = new BigDecimal("2");
    private static final BigDecimal THREE = new BigDecimal("3");

    private JiraWorklog register(long issueId, String hours, String note) {
        JiraWorklog worklog = new JiraWorklog();
        worklog.setIssueId(issueId);
        worklog.setWorkDate(today());
        worklog.setHoursSpent(new BigDecimal(hours));
        worklog.setNote(note);
        return worklogService.addWorklog(worklog);
    }

    // ==================== 9.1 登记与剩余工时扣减 ====================

    @Test
    void registerDeductsRemainingHours() {
        seedIssue(102, "NRM-2", 3L, "李四", "8", "5", null);
        JiraWorklog saved = register(102, "2", "修复空指针");

        assertEquals(0, new BigDecimal("3").compareTo(new BigDecimal(
                queryValue("SELECT remaining_hours FROM jira_issue WHERE issue_id = 102"))));
        assertEquals(0, new BigDecimal("3").compareTo(saved.getRemainingAfter()));
        // 登记人留痕（create_by）
        assertEquals("admin", queryValue("SELECT create_by FROM jira_worklog WHERE worklog_id = "
                + saved.getWorklogId()));
    }

    @Test
    void remainingHoursFloorIsZero() {
        seedIssue(102, "NRM-2", 3L, "李四", "8", "1", null);
        JiraWorklog saved = register(102, "2", "超时处理");

        assertEquals(0, BigDecimal.ZERO.compareTo(new BigDecimal(
                queryValue("SELECT remaining_hours FROM jira_issue WHERE issue_id = 102"))));
        assertEquals(0, BigDecimal.ZERO.compareTo(saved.getRemainingAfter()));
    }

    @Test
    void manualRemainingOverride() {
        seedIssue(102, "NRM-2", 3L, "李四", "8", "5", null);
        JiraWorklog worklog = new JiraWorklog();
        worklog.setIssueId(102L);
        worklog.setWorkDate(today());
        worklog.setHoursSpent(TWO);
        worklog.setNote("重新评估后调整");
        worklog.setRemainingAfter(new BigDecimal("8"));
        JiraWorklog saved = worklogService.addWorklog(worklog);

        assertEquals(0, new BigDecimal("8").compareTo(new BigDecimal(
                queryValue("SELECT remaining_hours FROM jira_issue WHERE issue_id = 102"))));
        assertEquals(0, new BigDecimal("8").compareTo(saved.getRemainingAfter()));
    }

    @Test
    void registerValidatesRequiredFields() {
        seedIssue(102, "NRM-2", 3L, "李四", "8", "5", null);

        JiraWorklog noDate = new JiraWorklog();
        noDate.setIssueId(102L);
        noDate.setHoursSpent(TWO);
        noDate.setNote("x");
        assertThrows(BusinessException.class, () -> worklogService.addWorklog(noDate));

        JiraWorklog noNote = new JiraWorklog();
        noNote.setIssueId(102L);
        noNote.setWorkDate(today());
        noNote.setHoursSpent(TWO);
        assertThrows(BusinessException.class, () -> worklogService.addWorklog(noNote));

        // 耗时 > 0、DECIMAL(6,1)
        assertThrows(BusinessException.class, () -> register(102, "0", "零耗时"));
        assertThrows(BusinessException.class, () -> register(102, "-1", "负耗时"));
        assertThrows(BusinessException.class, () -> register(102, "1.25", "两位小数"));
        assertEquals(0L, count("SELECT COUNT(1) FROM jira_worklog"));
    }

    // ==================== 9.1 编辑差额 ====================

    @Test
    void editRecalculatesDelta() {
        seedIssue(102, "NRM-2", 3L, "李四", "8", "5", null);
        JiraWorklog saved = register(102, "2", "修复空指针"); // 5 → 3

        JiraWorklog patch = new JiraWorklog();
        patch.setWorklogId(saved.getWorklogId());
        patch.setHoursSpent(THREE); // 撤销 2 再扣 3：3 + 2 - 3 = 2
        worklogService.editWorklog(patch);

        assertEquals(0, new BigDecimal("2").compareTo(new BigDecimal(
                queryValue("SELECT remaining_hours FROM jira_issue WHERE issue_id = 102"))));
        assertEquals(0, THREE.compareTo(new BigDecimal(
                queryValue("SELECT hours_spent FROM jira_worklog WHERE worklog_id = " + saved.getWorklogId()))));
        assertEquals(0, new BigDecimal("2").compareTo(new BigDecimal(
                queryValue("SELECT remaining_after FROM jira_worklog WHERE worklog_id = " + saved.getWorklogId()))));
    }

    @Test
    void editDeltaNeverBelowZero() {
        seedIssue(102, "NRM-2", 3L, "李四", "8", "5", null);
        JiraWorklog saved = register(102, "1", "小任务"); // 5 → 4

        JiraWorklog patch = new JiraWorklog();
        patch.setWorklogId(saved.getWorklogId());
        patch.setHoursSpent(new BigDecimal("6")); // 4 + 1 - 6 = -1 → 0
        worklogService.editWorklog(patch);

        assertEquals(0, BigDecimal.ZERO.compareTo(new BigDecimal(
                queryValue("SELECT remaining_hours FROM jira_issue WHERE issue_id = 102"))));
    }

    // ==================== 9.1 汇总与逻辑删除 ====================

    @Test
    void issueSummaryExcludesDeletedWorklogs() {
        seedIssue(102, "NRM-2", 3L, "李四", "8", "8", null);
        JiraWorklog first = register(102, "2", "登记 2h");
        register(102, "3.5", "登记 3.5h");

        Map<String, Object> summary = worklogService.selectIssueWorklogs(102L);
        assertEquals(0, new BigDecimal("5.5").compareTo((BigDecimal) summary.get("totalHours")));
        assertEquals(2, ((java.util.List<?>) summary.get("logs")).size());

        worklogService.removeWorklog(first.getWorklogId());
        summary = worklogService.selectIssueWorklogs(102L);
        assertEquals(0, new BigDecimal("3.5").compareTo((BigDecimal) summary.get("totalHours")));
        assertEquals(1, ((java.util.List<?>) summary.get("logs")).size());
        // 删除为逻辑删除，且不反向恢复剩余工时（单向语义）
        assertEquals(1L, count("SELECT COUNT(1) FROM jira_worklog WHERE del_flag = 2"));
    }

    // ==================== 9.2 同步：登记即同步 ====================

    @Test
    void registerSyncsWhenEnabled() {
        seedWorkTask(900, "修复登录缺陷", "DOING", "张伟");
        seedIssue(102, "NRM-2", 3L, "李四", "8", "5", null);
        exec("UPDATE jira_issue SET work_task_id = 900 WHERE issue_id = 102");
        worklogService.setSyncEnabled(true);

        JiraWorklog saved = register(102, "2", "修复空指针");

        assertEquals(1, workLogService.inserted.size());
        WorkLog log = workLogService.inserted.get(0);
        assertEquals(900L, log.getTaskId());
        assertEquals(today(), log.getWorkDate());
        assertEquals(0, TWO.compareTo(log.getHoursSpent()));
        assertTrue(log.getContent().contains("NRM-2"), "日志内容必须含 Issue 编号");
        assertTrue(log.getContent().contains("修复空指针"));
        assertEquals(1L, log.getUserId());
        assertEquals("admin", log.getUsername());
        // 回写 synced_work_log_id
        assertEquals(log.getLogId(), saved.getSyncedWorkLogId());
        assertEquals(1, saved.getSyncFlag());
        assertEquals(String.valueOf(log.getLogId()), queryValue(
                "SELECT synced_work_log_id FROM jira_worklog WHERE worklog_id = " + saved.getWorklogId()));
    }

    @Test
    void registerDoesNotSyncWhenDisabled() {
        seedIssue(102, "NRM-2", 3L, "李四", "8", "5", null);
        // 默认关
        JiraWorklog saved = register(102, "2", "开关关闭");

        assertTrue(workLogService.inserted.isEmpty());
        assertEquals(0, saved.getSyncFlag());
        assertNull(saved.getSyncedWorkLogId());
    }

    // ==================== 9.2 同步：关闭期间不补同步 ====================

    @Test
    void closedPeriodRegistrationsAreNotBackfilled() {
        seedIssue(102, "NRM-2", 3L, "李四", "8", "8", null);
        // 关闭期间登记 2 条
        register(102, "1", "关闭期间 1");
        register(102, "2", "关闭期间 2");
        assertTrue(workLogService.inserted.isEmpty());

        // 开启后仅新登记触发同步，此前 2 条不自动补
        worklogService.setSyncEnabled(true);
        JiraWorklog after = register(102, "1", "开启后新登记");

        assertEquals(1, workLogService.inserted.size());
        assertTrue(workLogService.inserted.get(0).getContent().contains("开启后新登记"));
        assertEquals(1, after.getSyncFlag());
        // 关闭期间的两条保持未同步
        assertEquals(2L, count("SELECT COUNT(1) FROM jira_worklog WHERE sync_flag = 0"));
        assertEquals(1L, count("SELECT COUNT(1) FROM jira_worklog WHERE sync_flag = 1"));
    }

    // ==================== 9.2 同步：修改登记不反向改日志 ====================

    @Test
    void editDoesNotReverseSyncedLogButSyncsPositiveDelta() {
        seedIssue(102, "NRM-2", 3L, "李四", "8", "8", null);
        worklogService.setSyncEnabled(true);
        JiraWorklog saved = register(102, "2", "修复空指针"); // 日志 A：2h

        // 2h → 3h：原日志保持 2h 不变，正向差额 1h 生成一条新日志
        JiraWorklog patch = new JiraWorklog();
        patch.setWorklogId(saved.getWorklogId());
        patch.setHoursSpent(THREE);
        worklogService.editWorklog(patch);

        assertEquals(2, workLogService.inserted.size());
        assertEquals(0, TWO.compareTo(workLogService.inserted.get(0).getHoursSpent()));
        assertEquals(0, BigDecimal.ONE.compareTo(workLogService.inserted.get(1).getHoursSpent()));
        assertTrue(workLogService.inserted.get(1).getContent().contains("NRM-2"));
        // 原登记的 synced_work_log_id 不被覆盖
        assertEquals(workLogService.inserted.get(0).getLogId(), saved.getSyncedWorkLogId());
        Long syncedId = workLogService.inserted.get(0).getLogId();

        // 3h → 2h：负向差额不反向改动日志（无新日志，既有日志不变）
        JiraWorklog shrink = new JiraWorklog();
        shrink.setWorklogId(saved.getWorklogId());
        shrink.setHoursSpent(TWO);
        worklogService.editWorklog(shrink);

        assertEquals(2, workLogService.inserted.size());
        assertEquals(0, TWO.compareTo(workLogService.inserted.get(0).getHoursSpent()));
        assertEquals(syncedId, Long.valueOf(queryValue(
                "SELECT synced_work_log_id FROM jira_worklog WHERE worklog_id = " + saved.getWorklogId())));
    }

    @Test
    void editUnsyncedRegistrationDoesNotSyncEvenWhenEnabled() {
        seedIssue(102, "NRM-2", 3L, "李四", "8", "8", null);
        // 关闭期间登记（sync_flag=0）
        JiraWorklog saved = register(102, "2", "关闭期间");
        // 开启后编辑：不回补（该登记仍不同步）
        worklogService.setSyncEnabled(true);
        JiraWorklog patch = new JiraWorklog();
        patch.setWorklogId(saved.getWorklogId());
        patch.setHoursSpent(THREE);
        worklogService.editWorklog(patch);

        assertTrue(workLogService.inserted.isEmpty());
        assertEquals(0, saved.getSyncFlag());
    }

    @Test
    void deleteDoesNotTouchSyncedLog() {
        seedIssue(102, "NRM-2", 3L, "李四", "8", "8", null);
        worklogService.setSyncEnabled(true);
        JiraWorklog saved = register(102, "2", "修复空指针");
        assertEquals(1, workLogService.inserted.size());

        worklogService.removeWorklog(saved.getWorklogId());
        // 已生成的工作日志保持不变
        assertEquals(1, workLogService.inserted.size());
    }

    // ==================== 9.3 Issue 关联 work_task ====================

    @Test
    void linkTaskSingleLimitAndSummary() {
        seedWorkTask(900, "修复登录缺陷", "DOING", "张伟");
        seedWorkTask(901, "另一个任务", "TODO", "李四");
        seedIssue(102, "NRM-2", 3L, "李四", "8", "8", null);

        workBridge.linkTask(102L, 900L);
        assertEquals("900", queryValue("SELECT work_task_id FROM jira_issue WHERE issue_id = 102"));
        // 关联留痕
        assertEquals(1L, count("SELECT COUNT(1) FROM jira_change_history WHERE issue_id = 102"
                + " AND field_name = '关联任务'"));

        // 单关联上限：再关联第二个 → 业务错误
        BusinessException ex = assertThrows(BusinessException.class,
                () -> workBridge.linkTask(102L, 901L));
        assertEquals("每个 Issue 只能关联一个工作任务", ex.getMessage());

        // 摘要展示（标题/状态/负责人/进度）
        JiraIssue issue = new JiraIssue();
        issue.setIssueId(102L);
        issue.setWorkTaskId(900L);
        workBridge.fillTaskSummary(issue);
        assertEquals("修复登录缺陷", issue.getWorkTaskTitle());
        assertEquals("DOING", issue.getWorkTaskStatus());
        assertEquals("张伟", issue.getWorkTaskAssignee());
        assertEquals(40, issue.getWorkTaskProgress());

        // 解除关联：置空 + 留痕，不动 work_task
        workBridge.unlinkTask(102L);
        assertNull(queryValue("SELECT work_task_id FROM jira_issue WHERE issue_id = 102"));
        assertEquals("DOING", queryValue("SELECT status FROM work_task WHERE task_id = 900"));
        assertEquals(2L, count("SELECT COUNT(1) FROM jira_change_history WHERE issue_id = 102"
                + " AND field_name = '关联任务'"));
    }

    @Test
    void linkTaskValidatesTaskExists() {
        seedIssue(102, "NRM-2", 3L, "李四", "8", "8", null);
        assertThrows(BusinessException.class, () -> workBridge.linkTask(102L, 404L));
    }

    // ==================== 9.1 预估工时变更留痕 ====================

    @Test
    void estimateChangeRecordedInHistory() {
        seedIssue(102, "NRM-2", 3L, "李四", "8", "5", null);
        JiraIssue db = new JiraIssue();
        db.setIssueId(102L);
        db.setEstimateHours(new BigDecimal("8"));
        JiraIssue patch = new JiraIssue();
        patch.setEstimateHours(new BigDecimal("5"));

        historyService.recordIssueChanges(db, patch, null, "LIST");

        assertEquals("预估工时", queryValue("SELECT field_name FROM jira_change_history"
                + " WHERE issue_id = 102"));
        assertEquals("8h", queryValue("SELECT old_value FROM jira_change_history WHERE issue_id = 102"));
        assertEquals("5h", queryValue("SELECT new_value FROM jira_change_history WHERE issue_id = 102"));
    }

    // ==================== 9.4 报表聚合 ====================

    @Test
    void reportAggregatesByDayAndAssignee() {
        seedIssue(102, "NRM-2", 3L, "李四", "8", "8", 51L);
        seedIssue(105, "NRM-5", 2L, "张伟", "8", "8", 51L);
        LocalDate now = today();

        JiraWorklog w1 = new JiraWorklog();
        w1.setIssueId(102L);
        w1.setWorkDate(now.minusDays(1));
        w1.setHoursSpent(TWO);
        w1.setNote("lisi 昨天 2h");
        worklogService.addWorklog(w1);

        JiraWorklog w2 = new JiraWorklog();
        w2.setIssueId(102L);
        w2.setWorkDate(now);
        w2.setHoursSpent(new BigDecimal("6"));
        w2.setNote("lisi 今天 6h");
        worklogService.addWorklog(w2);

        JiraWorklog w3 = new JiraWorklog();
        w3.setIssueId(105L);
        w3.setWorkDate(now);
        w3.setHoursSpent(new BigDecimal("4"));
        w3.setNote("zhangwei 今天 4h");
        worklogService.addWorklog(w3);

        // 全量：总 12h；人员维度按归属 Issue 经办人聚合（lisi 名下 Issue 登记 8h）
        Map<String, Object> report = worklogService.selectReport(new JiraWorklogQuery());
        assertEquals(0, new BigDecimal("12").compareTo((BigDecimal) report.get("totalHours")));
        assertEquals(3, report.get("count"));

        java.util.List<Map<String, Object>> byUser =
                (java.util.List<Map<String, Object>>) report.get("byUser");
        assertEquals(2, byUser.size());
        assertEquals("李四", byUser.get(0).get("assigneeName"));
        assertEquals(0, new BigDecimal("8").compareTo((BigDecimal) byUser.get(0).get("hours")));
        assertEquals("张伟", byUser.get(1).get("assigneeName"));

        java.util.List<Map<String, Object>> byDay =
                (java.util.List<Map<String, Object>>) report.get("byDay");
        assertEquals(2, byDay.size());
        assertEquals(now.minusDays(1).toString(), byDay.get(0).get("workDate"));
        assertEquals(0, new BigDecimal("2").compareTo((BigDecimal) byDay.get(0).get("hours")));
        assertEquals(now.toString(), byDay.get(1).get("workDate"));
        assertEquals(0, new BigDecimal("10").compareTo((BigDecimal) byDay.get(1).get("hours")));

        // 按人员过滤（Issue 经办人维度）
        JiraWorklogQuery byAssignee = new JiraWorklogQuery();
        byAssignee.setAssigneeId(3L);
        Map<String, Object> lisiReport = worklogService.selectReport(byAssignee);
        assertEquals(0, new BigDecimal("8").compareTo((BigDecimal) lisiReport.get("totalHours")));

        // 按 Sprint / 日期范围过滤
        JiraWorklogQuery sprintQ = new JiraWorklogQuery();
        sprintQ.setSprintId(51L);
        assertEquals(0, new BigDecimal("12").compareTo(
                (BigDecimal) worklogService.selectReport(sprintQ).get("totalHours")));

        JiraWorklogQuery dayQ = new JiraWorklogQuery();
        dayQ.setBeginDate(now.toString());
        dayQ.setEndDate(now.toString());
        assertEquals(0, new BigDecimal("10").compareTo(
                (BigDecimal) worklogService.selectReport(dayQ).get("totalHours")));
    }

    @Test
    void reportRespectsDataPermissionForNonAdmin() {
        seedIssue(102, "NRM-2", 3L, "李四", "8", "8", 51L);
        seedIssue(105, "NRM-5", 2L, "张伟", "8", "8", null);
        register(102, "2", "lisi 的登记");
        register(105, "3", "zhangwei 的登记");

        // lisi（非超管、非项目成员）：只能看到经办人是自己的 Issue 的登记
        loginAs(3L, "lisi", false);
        Map<String, Object> report = worklogService.selectReport(new JiraWorklogQuery());
        assertEquals(1, report.get("count"));
        assertEquals(0, new BigDecimal("2").compareTo((BigDecimal) report.get("totalHours")));
    }

    // ==================== 9.2 开关读写 ====================

    @Test
    void syncSwitchRoundTrip() {
        assertFalse(worklogService.isSyncEnabled());
        worklogService.setSyncEnabled(true);
        assertTrue(worklogService.isSyncEnabled());
        worklogService.setSyncEnabled(false);
        assertFalse(worklogService.isSyncEnabled());
        // 兼容 1/0 值
        configService.store.put("jira.worklog.sync", "1");
        assertTrue(worklogService.isSyncEnabled());
    }
}
