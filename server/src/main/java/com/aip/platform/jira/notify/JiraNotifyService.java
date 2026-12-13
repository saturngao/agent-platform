package com.aip.platform.jira.notify;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraNotification;
import com.aip.platform.jira.mapper.JiraNotificationMapper;
import com.aip.platform.jira.mapper.JiraWatcherMapper;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.system.entity.Config;
import com.aip.platform.system.entity.User;
import com.aip.platform.system.service.ISysConfigService;
import com.aip.platform.work.mail.MailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * JIRA 通知服务（design D10）
 *
 * <p>链路：事件入口 → 接收人计算（关注者 + 直接相关人，排除操作人自己）→
 * 写 {@code jira_notification}（批量事件按用户聚合一条，batch_ids 存编号列表）→
 * 按个人偏好决定是否委托 work 的 {@link MailService} 发邮件（失败仅记日志，不影响站内通知）。</p>
 *
 * <p>批量聚合：同一用户在同一批量事件中涉及的多个 Issue 聚合为一条通知，
 * batch_ids 只存该用户实际涉及的编号（spec：lisi 关注其中 5 个 → 1 条聚合通知列出 5 个编号）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class JiraNotifyService {

    private final JiraNotificationMapper notificationMapper;
    private final JiraWatcherMapper watcherMapper;
    private final ISysConfigService configService;
    private final MailService mailService;

    // ==================== 事件入口 ====================

    /**
     * @提及：被提及用户收到含评论摘要与 Issue 编号的站内通知
     *
     * @param mentionedUserIds 评论中解析出的用户 ID（含不存在用户已被过滤）
     * @param commentSummary   评论摘要
     */
    public void notifyMentioned(JiraIssue issue, Collection<Long> mentionedUserIds, String commentSummary) {
        if (CollUtil.isEmpty(mentionedUserIds)) {
            return;
        }
        Long operator = SecurityUtils.getUserId();
        for (Long userId : mentionedUserIds) {
            if (userId == null || userId.equals(operator)) {
                continue;
            }
            create(userId, JiraConstants.EVENT_MENTIONED,
                    "「" + issue.getIssueNo() + "」" + operatorName() + " 提及了你",
                    commentSummary, issue.getIssueNo(), null);
        }
    }

    /**
     * 收到评论：通知关注者 + 报告人 + 经办人（排除操作人与被提及者——后者走 MENTIONED 事件）
     */
    public void notifyCommented(JiraIssue issue, String commentSummary, Collection<Long> mentionedUserIds) {
        Set<Long> receivers = relatedReceivers(issue);
        if (CollUtil.isNotEmpty(mentionedUserIds)) {
            receivers.removeAll(mentionedUserIds);
        }
        String content = operatorName() + " 评论了「" + issue.getIssueNo() + " " + issue.getTitle()
                + "」：" + commentSummary;
        for (Long userId : receivers) {
            create(userId, JiraConstants.EVENT_COMMENTED,
                    "「" + issue.getIssueNo() + "」有新评论", content, issue.getIssueNo(), null);
        }
    }

    /**
     * Issue 被指派：通知新经办人与关注者
     */
    public void notifyAssigned(JiraIssue issue) {
        Set<Long> receivers = relatedReceivers(issue);
        String content = operatorName() + " 将「" + issue.getIssueNo() + " " + issue.getTitle()
                + "」指派给 " + StrUtil.blankToDefault(issue.getAssigneeName(), "你");
        for (Long userId : receivers) {
            create(userId, JiraConstants.EVENT_ASSIGNED,
                    "「" + issue.getIssueNo() + "」被指派", content, issue.getIssueNo(), null);
        }
    }

    /**
     * Issue 被转迁：通知全部关注者与直接相关人（单条事件）
     */
    public void notifyTransitioned(JiraIssue issue, String fromStatusName, String toStatusName) {
        Set<Long> receivers = relatedReceivers(issue);
        String content = operatorName() + " 将「" + issue.getIssueNo() + " " + issue.getTitle()
                + "」由「" + StrUtil.blankToDefault(fromStatusName, "-") + "」转迁为「" + toStatusName + "」";
        for (Long userId : receivers) {
            create(userId, JiraConstants.EVENT_TRANSITIONED,
                    "「" + issue.getIssueNo() + "」状态变更为「" + toStatusName + "」",
                    content, issue.getIssueNo(), null);
        }
    }

    /**
     * 批量转迁聚合通知（spec 通知频率约束）：一次批量操作 N 个 Issue，
     * 每个接收人仅收到 1 条聚合通知，batch_ids 列出其涉及的编号。
     *
     * <p>批量转迁入口（列表批量/看板批量）在状态流转任务组实现，届时调用本方法。</p>
     *
     * @return 接收人数量（即生成的通知条数）
     */
    public int notifyTransitionBatch(List<JiraIssue> issues, String fromStatusName, String toStatusName) {
        return notifyBatch(issues, JiraConstants.EVENT_TRANSITIONED,
                fromStatusName, toStatusName);
    }

    /**
     * 通用批量聚合（Sprint 启动/关闭、批量转迁等批量事件的公共路径）
     */
    public int notifyBatch(List<JiraIssue> issues, String eventType,
                           String fromValue, String toValue) {
        if (CollUtil.isEmpty(issues)) {
            return 0;
        }
        Long operator = SecurityUtils.getUserId();
        // 接收人 → 其涉及的 Issue 编号列表（同一用户聚合一条）
        Map<Long, List<String>> receiverIssueNos = new LinkedHashMap<>();
        for (JiraIssue issue : issues) {
            Set<Long> receivers = relatedReceivers(issue);
            receivers.remove(operator);
            for (Long userId : receivers) {
                receiverIssueNos.computeIfAbsent(userId, k -> new ArrayList<>()).add(issue.getIssueNo());
            }
        }
        String opName = operatorName();
        for (Map.Entry<Long, List<String>> entry : receiverIssueNos.entrySet()) {
            List<String> nos = entry.getValue();
            String batchIds = String.join(",", nos);
            String title = nos.size() + " 个 Issue " + eventLabel(eventType) + "「" + toValue + "」";
            String content = opName + " 批量操作：" + eventLabel(eventType) + "「"
                    + StrUtil.blankToDefault(fromValue, "-") + "」→「" + toValue + "」，涉及编号："
                    + batchIds;
            create(entry.getKey(), eventType, title, content, nos.get(0), batchIds);
        }
        return receiverIssueNos.size();
    }

    /**
     * 通用单事件通知（Sprint 启动/关闭、逾期提醒、工作流失败等后续任务组的入口）
     */
    public void notifyUsers(Collection<Long> userIds, String eventType, String title, String content,
                            String issueNo, String batchIds) {
        if (CollUtil.isEmpty(userIds)) {
            return;
        }
        for (Long userId : userIds) {
            create(userId, eventType, title, content, issueNo, batchIds);
        }
    }

    // ==================== 邮件偏好 ====================

    /** 偏好值为空数组时的哨兵（与"未设置=默认值"区分） */
    private static final String PREF_NONE = "NONE";

    /** 读取个人邮件偏好事件类型列表（未设置时默认仅 @提及与指派） */
    public List<String> getMailPrefs(Long userId) {
        String value = readPrefValue(userId);
        if (StrUtil.isBlank(value)) {
            value = JiraConstants.DEFAULT_MAIL_EVENTS;
        }
        if (PREF_NONE.equals(value.trim())) {
            return List.of();
        }
        return Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
    }

    /** 保存个人邮件偏好事件类型列表 */
    public void saveMailPrefs(Long userId, List<String> eventTypes) {
        String key = JiraConstants.MAIL_PREF_KEY_PREFIX + userId;
        String value = CollUtil.isEmpty(eventTypes) ? PREF_NONE : String.join(",", eventTypes);
        if (configService.setConfigValue(key, value) == 0) {
            Config config = new Config();
            config.setConfigName("JIRA 邮件通知偏好-" + userId);
            config.setConfigKey(key);
            config.setConfigValue(value);
            config.setConfigType(1);
            configService.insertConfig(config);
        }
    }

    /** 事件是否对该用户开启邮件通知 */
    public boolean mailEnabled(Long userId, String eventType) {
        return getMailPrefs(userId).contains(eventType);
    }

    // ==================== 私有辅助 ====================

    /** 关注者 + 报告人 + 经办人，排除操作人自己 */
    private Set<Long> relatedReceivers(JiraIssue issue) {
        Set<Long> receivers = new LinkedHashSet<>(watcherMapper.selectWatcherUserIds(issue.getIssueId()));
        if (issue.getAssigneeId() != null) {
            receivers.add(issue.getAssigneeId());
        }
        if (issue.getReporterId() != null) {
            receivers.add(issue.getReporterId());
        }
        Long operator = SecurityUtils.getUserId();
        if (operator != null) {
            receivers.remove(operator);
        }
        receivers.remove(null);
        return receivers;
    }

    /** 落一条站内通知 + 按偏好尝试邮件（失败仅记日志） */
    private void create(Long userId, String eventType, String title, String content,
                        String issueNo, String batchIds) {
        JiraNotification notification = new JiraNotification();
        notification.setUserId(userId);
        notification.setEventType(eventType);
        notification.setTitle(truncate(title, 200));
        notification.setContent(truncate(content, 2000));
        notification.setIssueNo(issueNo);
        notification.setBatchIds(batchIds);
        notification.setReadFlag(0);
        notificationMapper.insert(notification);
        sendMailIfPreferred(userId, eventType, title, content);
    }

    /** 按事件类型个人偏好发送邮件；未开启直接跳过（记调试日志），发送失败仅记日志 */
    private void sendMailIfPreferred(Long userId, String eventType, String title, String content) {
        if (!mailEnabled(userId, eventType)) {
            log.debug("[JIRA] 用户 {} 未开启 {} 邮件通知，跳过发送", userId, eventType);
            return;
        }
        try {
            User user = notificationMapper.selectUsersByIds(List.of(userId)).stream()
                    .filter(u -> Objects.equals(u.getUserId(), userId)).findFirst().orElse(null);
            if (user == null || StrUtil.isBlank(user.getEmail())) {
                log.info("[JIRA] 用户 {} 未配置邮箱，跳过 {} 邮件通知", userId, eventType);
                return;
            }
            String html = "<p>" + escape(title) + "</p><p>" + escape(content) + "</p>";
            mailService.sendHtml(new String[]{user.getEmail()}, null,
                    "[JIRA] " + title, html);
            log.info("[JIRA] 已向用户 {} 发送 {} 邮件通知", userId, eventType);
        } catch (Exception e) {
            log.warn("[JIRA] 邮件通知发送失败（不影响站内通知）userId={} event={}：{}",
                    userId, eventType, e.getMessage());
        }
    }

    private String readPrefValue(Long userId) {
        try {
            return configService.selectConfigValueByKey(
                    JiraConstants.MAIL_PREF_KEY_PREFIX + userId);
        } catch (Exception e) {
            log.warn("[JIRA] 读取邮件偏好失败，按默认处理：{}", e.getMessage());
            return null;
        }
    }

    private static String operatorName() {
        String username = SecurityUtils.getUsername();
        return StrUtil.blankToDefault(username, "有人");
    }

    private static String eventLabel(String eventType) {
        return switch (eventType == null ? "" : eventType) {
            case JiraConstants.EVENT_TRANSITIONED -> "状态变更为";
            case JiraConstants.EVENT_ASSIGNED -> "指派给";
            case JiraConstants.EVENT_SPRINT -> "Sprint 事件";
            default -> eventType;
        };
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** 截断（中文安全，按字符数） */
    private static String truncate(String s, int max) {
        if (s == null || s.length() <= max) {
            return s;
        }
        return s.substring(0, max);
    }
}
