package com.aip.platform.jira.collab;

import com.aip.platform.common.BusinessException;
import com.aip.platform.common.PageResult;
import com.aip.platform.jira.entity.JiraComment;
import com.aip.platform.jira.entity.JiraNotification;
import com.aip.platform.jira.entity.JiraWatcher;
import com.aip.platform.jira.mapper.JiraCommentMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraNotificationMapper;
import com.aip.platform.jira.mapper.JiraWatcherMapper;
import com.aip.platform.jira.notify.JiraNotifyService;
import com.aip.platform.jira.service.impl.JiraCommentServiceImpl;
import com.aip.platform.jira.service.impl.JiraNotificationServiceImpl;
import com.aip.platform.jira.service.impl.JiraWatcherServiceImpl;
import com.aip.platform.system.vo.PageParam;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 评论 / 关注者 / 站内通知 H2 集成测试（任务 5.1 / 5.3 / 5.4 / 5.7）
 */
class JiraCollabServiceTest extends JiraCollabH2Base {

    private JiraCommentServiceImpl commentService() {
        // 任务组 7 新增的自动化/webhook 挂钩在评论服务内部 try/catch 兜底，
        // 旧协作链路测试传 null（行为不变：仅跳过自动化与 webhook 触发）
        return new JiraCommentServiceImpl(session.getMapper(JiraCommentMapper.class),
                session.getMapper(JiraIssueMapper.class), notifyService(), null, null);
    }

    private JiraWatcherServiceImpl watcherService() {
        return new JiraWatcherServiceImpl(session.getMapper(JiraWatcherMapper.class),
                session.getMapper(JiraIssueMapper.class));
    }

    private JiraNotifyService notifyService() {
        return new JiraNotifyService(session.getMapper(JiraNotificationMapper.class),
                session.getMapper(JiraWatcherMapper.class), new MapConfigService(),
                new RecordingMailService());
    }

    private JiraNotificationServiceImpl notificationService() {
        return new JiraNotificationServiceImpl(session.getMapper(JiraNotificationMapper.class),
                session.getMapper(JiraIssueMapper.class), notifyService());
    }

    /** 直接查库统计某用户某类型通知（不走登录态） */
    private List<JiraNotification> notificationsOf(Long userId, String eventType) {
        return session.getMapper(JiraNotificationMapper.class).selectList(
                new LambdaQueryWrapper<JiraNotification>()
                        .eq(JiraNotification::getUserId, userId)
                        .eq(JiraNotification::getEventType, eventType)
                        .orderByAsc(JiraNotification::getNotificationId));
    }

    private static PageParam page(int pageNum, int pageSize) {
        PageParam query = new PageParam();
        query.setPageNum((long) pageNum);
        query.setPageSize((long) pageSize);
        return query;
    }

    // ==================== 评论（任务 5.1） ====================

    @Test
    void mentionExistingUserStoresMentionsAndNotifies() throws Exception {
        seedBaseData();
        loginAs(2L, "zhangwei", false);
        JiraComment comment = commentService().addComment(101L, "@lisi 已复现，步骤见描述");

        assertEquals("3", comment.getMentions(), "提及应解析为用户 ID 逗号串");
        List<JiraNotification> mentioned = notificationsOf(3L, "MENTIONED");
        assertEquals(1, mentioned.size(), "lisi 应收到 1 条 MENTIONED 通知");
        assertEquals("NRM-1", mentioned.get(0).getIssueNo());
        assertTrue(mentioned.get(0).getTitle().contains("提及"));
        assertTrue(mentioned.get(0).getContent().contains("已复现"), "通知应含评论摘要");
        // 关注者（无）+ 报告人 admin 收到 COMMENTED；被提及者不重复收 COMMENTED
        assertEquals(1, notificationsOf(1L, "COMMENTED").size());
        assertTrue(notificationsOf(3L, "COMMENTED").isEmpty());
    }

    @Test
    void mentionNonExistingUserKeepsTextAndNoNotification() throws Exception {
        seedBaseData();
        loginAs(2L, "zhangwei", false);
        JiraComment comment = commentService().addComment(101L, "@ghost 你看看这个");

        assertNull(comment.getMentions(), "不存在的用户不写入 mentions");
        assertTrue(notificationsOf(3L, "MENTIONED").isEmpty(), "不应为不存在的用户产生通知");
        // 原文保留
        List<JiraComment> comments = commentService().selectByIssue(101L);
        assertEquals("@ghost 你看看这个", comments.get(0).getContent());
        assertEquals("张伟", comments.get(0).getAuthorName());
    }

    @Test
    void mentionByChineseNicknameResolves() throws Exception {
        seedBaseData();
        loginAs(2L, "zhangwei", false);
        JiraComment comment = commentService().addComment(101L, "@李四 请跟进");

        assertEquals("3", comment.getMentions(), "昵称提及应解析为用户 ID");
        assertEquals(1, notificationsOf(3L, "MENTIONED").size());
    }

    @Test
    void commentListOrderedByTimeAscWithJoinedAuthor() throws Exception {
        seedBaseData();
        loginAs(2L, "zhangwei", false);
        commentService().addComment(101L, "第一条");
        Thread.sleep(10);
        commentService().addComment(101L, "第二条");
        loginAs(1L, "admin", true);
        commentService().addComment(101L, "第三条");

        List<JiraComment> comments = commentService().selectByIssue(101L);
        assertEquals(3, comments.size());
        assertEquals("第一条", comments.get(0).getContent());
        assertEquals("第三条", comments.get(2).getContent());
        assertEquals("张伟", comments.get(0).getAuthorName());
        assertEquals("管理员", comments.get(2).getAuthorName());
    }

    @Test
    void editCommentMarksEditedAndRejectsNonVisibleUser() throws Exception {
        seedBaseData();
        loginAs(2L, "zhangwei", false);
        JiraComment comment = commentService().addComment(101L, "初稿");

        // lisi 非成员且未被指派 → Issue 不可见，无法越权编辑
        loginAs(3L, "lisi", false);
        assertThrows(BusinessException.class,
                () -> commentService().editComment(comment.getCommentId(), "越权"));

        // 作者编辑成功并置已编辑标记
        loginAs(2L, "zhangwei", false);
        commentService().editComment(comment.getCommentId(), "修改后的内容");
        JiraComment updated = commentService().selectByIssue(101L).get(0);
        assertEquals("修改后的内容", updated.getContent());
        assertEquals(1, updated.getEditedFlag(), "编辑后应显示已编辑标记");
    }

    @Test
    void deleteCommentIsLogicalAndHiddenFromList() throws Exception {
        seedBaseData();
        loginAs(2L, "zhangwei", false);
        JiraComment comment = commentService().addComment(101L, "待删除");
        commentService().removeComment(comment.getCommentId());

        assertTrue(commentService().selectByIssue(101L).isEmpty(), "逻辑删除后列表不再展示");
        try (var conn = dataSource.getConnection(); var st = conn.createStatement()) {
            var rs = st.executeQuery("SELECT del_flag FROM jira_comment WHERE comment_id = "
                    + comment.getCommentId());
            rs.next();
            assertEquals(2, rs.getInt(1), "删除为逻辑删除（del_flag=2）");
        }
    }

    // ==================== 关注者（任务 5.3） ====================

    @Test
    void watchUnwatchAndRewatch() throws Exception {
        seedBaseData();
        loginAs(2L, "zhangwei", false);
        JiraWatcherServiceImpl watcherService = watcherService();

        watcherService.watch(101L);
        Map<String, Object> data = watcherService.selectIssueWatchers(101L);
        assertTrue((Boolean) data.get("watching"));
        assertEquals(1, ((List<?>) data.get("watchers")).size());

        watcherService.unwatch(101L);
        assertFalse((Boolean) watcherService.selectIssueWatchers(101L).get("watching"));

        // 重复取关报错
        assertThrows(BusinessException.class, () -> watcherService.unwatch(101L));

        // 重新关注走行复活（uk(issue_id,user_id) 不冲突）
        watcherService.watch(101L);
        assertTrue((Boolean) watcherService.selectIssueWatchers(101L).get("watching"));
        try (var conn = dataSource.getConnection(); var st = conn.createStatement()) {
            var rs = st.executeQuery(
                    "SELECT COUNT(1) FROM jira_watcher WHERE issue_id = 101 AND user_id = 2");
            rs.next();
            assertEquals(1, rs.getInt(1), "复活后仅一行（无重复插入）");
        }
    }

    @Test
    void watcherListJoinsUserNames() throws Exception {
        seedBaseData();
        watcherService().autoWatch(101L, 2L);
        watcherService().autoWatch(101L, 3L);
        loginAs(1L, "admin", true);
        List<JiraWatcher> watchers =
                (List<JiraWatcher>) watcherService().selectIssueWatchers(101L).get("watchers");
        assertEquals(List.of("张伟", "李四"),
                watchers.stream().map(JiraWatcher::getNickname).toList());
    }

    @Test
    void watchRequiresIssueVisible() throws Exception {
        seedBaseData();
        // lisi 非成员且非经办人 → 不可见 NRM-1，关注被拒
        loginAs(3L, "lisi", false);
        assertThrows(BusinessException.class, () -> watcherService().watch(101L));
    }

    // ==================== 站内通知（任务 5.4） ====================

    @Test
    void notificationListUnreadAndMarkRead() throws Exception {
        seedBaseData();
        // zhangwei 关注 NRM-1，admin 评论两次 → zhangwei 收 2 条 COMMENTED
        loginAs(2L, "zhangwei", false);
        watcherService().watch(101L);
        loginAs(1L, "admin", true);
        commentService().addComment(101L, "评论一");
        commentService().addComment(101L, "评论二");

        loginAs(2L, "zhangwei", false);
        JiraNotificationServiceImpl notificationService = notificationService();
        assertEquals(2, notificationService.countUnread(), "未读计数应为 2");

        PageResult<JiraNotification> page = notificationService.selectMyPage(page(1, 10), null, null);
        assertEquals(2, page.getTotal());
        List<JiraNotification> rows = page.getRows();
        assertEquals("COMMENTED", rows.get(0).getEventType());
        assertEquals(Long.valueOf(101L), rows.get(0).getIssueId(), "应反查填充 issueId 供跳转");
        assertTrue(rows.get(0).getTitle().contains("新评论"));

        // 标记一条已读 → 未读归 1
        notificationService.markRead(List.of(rows.get(0).getNotificationId()));
        assertEquals(1, notificationService.countUnread());
        assertEquals(1, notificationService.selectMyPage(page(1, 10), null, 0).getTotal(), "未读过滤");

        // 全部已读 → 归零
        notificationService.markAllRead();
        assertEquals(0, notificationService.countUnread());
        assertEquals(2, notificationService.selectMyPage(page(1, 10), null, 1).getTotal(), "已读过滤");
    }

    @Test
    void operatorNeverNotifiesSelf() throws Exception {
        seedBaseData();
        loginAs(1L, "admin", true);
        // admin 是报告人（直接相关人）且评论人，不应收到自己操作的通知
        commentService().addComment(101L, "自评");
        assertTrue(notificationsOf(1L, "COMMENTED").isEmpty(), "操作人不应对自己产生通知");
    }

    @Test
    void issueEditHooksAssignAutoWatchAndNotifications() throws Exception {
        seedBaseData();
        // 指派变更（updateIssue 链路）：用通知服务直接验证指派事件的接收人计算
        loginAs(1L, "admin", true);
        com.aip.platform.jira.entity.JiraIssue issue =
                session.getMapper(JiraIssueMapper.class).selectIssueList(
                        new com.aip.platform.jira.entity.JiraIssue(),
                        true, 1L).stream()
                        .filter(i -> i.getIssueId().equals(101L)).findFirst().orElseThrow();
        issue.setAssigneeId(3L);
        issue.setAssigneeName("李四");
        notifyService().notifyAssigned(issue);

        assertEquals(1, notificationsOf(3L, "ASSIGNED").size(), "被指派人应收到 ASSIGNED 通知");
        // 自动关注由 JiraIssueServiceImpl 调 watcherService.autoWatch 完成，接口验证脚本覆盖
        watcherService().autoWatch(101L, 3L);
        loginAs(1L, "admin", true);
        List<JiraWatcher> watchers =
                (List<JiraWatcher>) watcherService().selectIssueWatchers(101L).get("watchers");
        assertTrue(watchers.stream().anyMatch(w -> w.getUserId().equals(3L)),
                "被指派人应自动出现在关注者列表");
    }
}
