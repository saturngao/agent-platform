package com.aip.platform.jira.controller;

import com.aip.platform.common.PageResult;
import com.aip.platform.common.R;
import com.aip.platform.jira.entity.JiraNotification;
import com.aip.platform.jira.service.IJiraNotificationService;
import com.aip.platform.system.vo.PageParam;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * JIRA 站内通知接口（仅本人数据）
 */
@RestController
@RequestMapping("/api/jira/notification")
@RequiredArgsConstructor
public class JiraNotificationController {

    private final IJiraNotificationService notificationService;

    /**
     * 我的通知分页（query：eventType、readFlag；issueId 已按编号反查填充供跳转）
     */
    @GetMapping({"", "/list"})
    public R<PageResult<JiraNotification>> list(@RequestParam(value = "eventType", required = false) String eventType,
                                                @RequestParam(value = "readFlag", required = false) Integer readFlag,
                                                PageParam query) {
        return R.ok(notificationService.selectMyPage(query, eventType, readFlag));
    }

    /**
     * 未读数（走 idx_jn_user_read 索引 COUNT，供顶栏徽标 60s 轮询）
     */
    @GetMapping("/unread-count")
    public R<Long> unreadCount() {
        return R.ok(notificationService.countUnread());
    }

    /**
     * 批量标记已读
     */
    @PutMapping("/read/{ids}")
    public R<Void> read(@PathVariable("ids") List<Long> ids) {
        notificationService.markRead(ids);
        return R.ok();
    }

    /**
     * 全部标记已读
     */
    @PutMapping("/read-all")
    public R<Void> readAll() {
        notificationService.markAllRead();
        return R.ok();
    }

    /**
     * 我的邮件通知偏好：{eventTypes: [...]}
     */
    @GetMapping("/mail-prefs")
    public R<Map<String, Object>> mailPrefs() {
        Map<String, Object> data = new java.util.LinkedHashMap<>(1);
        data.put("eventTypes", notificationService.getMyMailPrefs());
        return R.ok(data);
    }

    /**
     * 保存我的邮件通知偏好（body：eventTypes: [...]，空数组=全部关闭）
     */
    @PutMapping("/mail-prefs")
    public R<Void> saveMailPrefs(@RequestBody Map<String, Object> body) {
        Object value = body.get("eventTypes");
        List<String> eventTypes = value instanceof List<?> list
                ? list.stream().map(String::valueOf).toList()
                : List.of();
        notificationService.saveMyMailPrefs(eventTypes);
        return R.ok();
    }
}
