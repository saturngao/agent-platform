package com.aip.platform.jira.service;

import com.aip.platform.common.PageResult;
import com.aip.platform.jira.entity.JiraNotification;

import java.util.List;

/**
 * JIRA 站内通知服务（列表/已读/未读计数/邮件偏好）
 */
public interface IJiraNotificationService {

    /** 当前用户的通知分页（issueId 按 issue_no 反查填充供前端跳转） */
    PageResult<JiraNotification> selectMyPage(com.aip.platform.system.vo.PageParam query,
                                              String eventType, Integer readFlag);

    /** 当前用户未读数（索引 COUNT） */
    long countUnread();

    /** 批量标记已读（仅本人的通知） */
    int markRead(List<Long> ids);

    /** 全部标记已读 */
    int markAllRead();

    /** 当前用户邮件偏好事件类型（默认仅 @提及与指派） */
    List<String> getMyMailPrefs();

    /** 保存当前用户邮件偏好 */
    void saveMyMailPrefs(List<String> eventTypes);
}
