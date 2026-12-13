package com.aip.platform.jira.collab;

import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraNotification;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraNotificationMapper;
import com.aip.platform.jira.mapper.JiraWatcherMapper;
import com.aip.platform.jira.notify.JiraNotifyService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 通知批量聚合去重与邮件偏好的 H2 集成测试（任务 5.4 / 5.5 / 5.7）
 *
 * <p>覆盖 spec「批量操作聚合通知」：批量转迁 20 个 Issue 且 lisi 关注其中 5 个，
 * lisi 仅收到 1 条聚合通知，batch_ids 列出涉及的 5 个编号；操作人不通知自己；
 * 邮件按事件类型偏好取舍（默认仅提及/指派，关闭偏好无邮件，失败不影响站内）。</p>
 */
class JiraNotifyAggregationTest extends JiraCollabH2Base {

    private JiraNotifyService notifyService(MapConfigService config, RecordingMailService mail) {
        return new JiraNotifyService(session.getMapper(JiraNotificationMapper.class),
                session.getMapper(JiraWatcherMapper.class), config, mail);
    }

    private List<JiraNotification> notificationsOf(Long userId, String eventType) {
        return session.getMapper(JiraNotificationMapper.class).selectList(
                new LambdaQueryWrapper<JiraNotification>()
                        .eq(JiraNotification::getUserId, userId)
                        .eq(JiraNotification::getEventType, eventType)
                        .orderByAsc(JiraNotification::getNotificationId));
    }

    /** 20 个 Issue（NRM-1..20，报告人 admin），lisi 关注前 5 个，zhangwei 关注后 15 个 */
    private List<JiraIssue> seedBatchIssues() throws Exception {
        seedBase();
        List<JiraIssue> issues = new ArrayList<>();
        try (var conn = dataSource.getConnection(); var st = conn.createStatement()) {
            for (int i = 1; i <= 20; i++) {
                long issueId = 100L + i;
                st.execute("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id,"
                        + " status_id, title, reporter_id, priority, del_flag) VALUES ("
                        + issueId + ", 'NRM-" + i + "', 1, 31, 11, '批量转迁用例" + i + "', 1, 'MEDIUM', 0)");
                if (i <= 5) {
                    st.execute("INSERT INTO jira_watcher (issue_id, user_id, del_flag, create_by)"
                            + " VALUES (" + issueId + ", 3, 0, 'lisi')");
                } else {
                    st.execute("INSERT INTO jira_watcher (issue_id, user_id, del_flag, create_by)"
                            + " VALUES (" + issueId + ", 2, 0, 'zhangwei')");
                }
                JiraIssue issue = new JiraIssue();
                issue.setIssueId(issueId);
                issue.setIssueNo("NRM-" + i);
                issue.setReporterId(1L);
                issues.add(issue);
            }
        }
        return issues;
    }

    @Test
    void batchTransition20IssuesProducesSingleAggregatedNotification() throws Exception {
        List<JiraIssue> issues = seedBatchIssues();
        loginAs(1L, "admin", true);
        MapConfigService config = new MapConfigService();
        RecordingMailService mail = new RecordingMailService();
        JiraNotifyService notifyService = notifyService(config, mail);

        int receivers = notifyService.notifyTransitionBatch(issues, "待办", "进行中");

        // lisi 关注 5 个 → 恰 1 条聚合通知，列出 5 个编号
        List<JiraNotification> lisiNotifications = notificationsOf(3L, "TRANSITIONED");
        assertEquals(1, lisiNotifications.size(), "lisi 应只收到 1 条聚合通知");
        JiraNotification aggregated = lisiNotifications.get(0);
        assertEquals("NRM-1,NRM-2,NRM-3,NRM-4,NRM-5", aggregated.getBatchIds());
        assertTrue(aggregated.getTitle().contains("5 个 Issue"), "标题应含聚合数量");
        assertTrue(aggregated.getContent().contains("NRM-5"), "内容含编号列表摘要");
        assertEquals("NRM-1", aggregated.getIssueNo());

        // zhangwei 关注 15 个 → 1 条聚合通知
        assertEquals(1, notificationsOf(2L, "TRANSITIONED").size());
        assertEquals(15, notificationsOf(2L, "TRANSITIONED").get(0).getBatchIds().split(",").length);

        // 操作人 admin（也是全部 Issue 的报告人）不通知自己
        assertTrue(notificationsOf(1L, "TRANSITIONED").isEmpty());

        // 两个接收人 → 2 条通知（不是 20 条）
        assertEquals(2, receivers);

        // 未读计数（索引 COUNT 等价路径）
        assertEquals(1, session.getMapper(JiraNotificationMapper.class).countUnread(3L));
    }

    @Test
    void mailPreferenceOffSkipsMailAndDefaultOnlyMentionAssigned() throws Exception {
        List<JiraIssue> issues = seedBatchIssues();
        loginAs(1L, "admin", true);
        MapConfigService config = new MapConfigService();
        RecordingMailService mail = new RecordingMailService();
        JiraNotifyService notifyService = notifyService(config, mail);

        // 默认偏好仅 MENTIONED/ASSIGNED → 批量转迁不触发邮件
        assertEquals(List.of("MENTIONED", "ASSIGNED"), notifyService.getMailPrefs(3L));
        notifyService.notifyTransitionBatch(issues, "待办", "进行中");
        assertEquals(0, mail.calls.get(), "默认偏好下转迁不应发邮件");
        // 站内通知正常
        assertEquals(1, notificationsOf(3L, "TRANSITIONED").size());

        // 显式关闭偏好（空列表）→ 提及事件也不发邮件
        notifyService.saveMailPrefs(3L, List.of());
        notifyService.notifyMentioned(issues.get(0), List.of(3L), "提及摘要");
        assertEquals(0, mail.calls.get(), "关闭偏好后不应发邮件");
        assertEquals(1, notificationsOf(3L, "MENTIONED").size(), "站内通知不受影响");

        // 开启 MENTIONED 偏好 → 邮件被尝试（桩抛异常=发送失败），站内通知仍产生
        notifyService.saveMailPrefs(3L, List.of("MENTIONED"));
        notifyService.notifyMentioned(issues.get(1), List.of(3L), "再次提及");
        assertEquals(1, mail.calls.get(), "开启偏好后应尝试发送邮件");
        assertEquals(2, notificationsOf(3L, "MENTIONED").size(), "发送失败不影响站内通知");
    }
}
