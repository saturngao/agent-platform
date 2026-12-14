package com.aip.platform.jira.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.PageResult;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.entity.JiraNotification;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraNotificationMapper;
import com.aip.platform.jira.notify.JiraNotifyService;
import com.aip.platform.jira.service.IJiraNotificationService;
import com.aip.platform.system.vo.PageParam;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * JIRA 站内通知实现（列表/已读/未读计数/邮件偏好）
 */
@Service
@RequiredArgsConstructor
public class JiraNotificationServiceImpl implements IJiraNotificationService {

    private final JiraNotificationMapper notificationMapper;
    private final JiraIssueMapper issueMapper;
    private final JiraNotifyService notifyService;

    @Override
    public PageResult<JiraNotification> selectMyPage(PageParam query, String eventType, Integer readFlag) {
        Long userId = SecurityUtils.requireUserId();
        IPage<JiraNotification> page = new Page<>(query.getPageNum(), query.getPageSize());
        IPage<JiraNotification> result = notificationMapper.selectMyPage(page, userId, eventType, readFlag);
        fillIssueIds(result.getRecords());
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public long countUnread() {
        return notificationMapper.countUnread(SecurityUtils.requireUserId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int markRead(List<Long> ids) {
        if (CollUtil.isEmpty(ids)) {
            return 0;
        }
        // 去重防重放
        Set<Long> distinct = new LinkedHashSet<>(ids);
        return notificationMapper.markRead(SecurityUtils.requireUserId(), distinct);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int markAllRead() {
        return notificationMapper.markAllRead(SecurityUtils.requireUserId());
    }

    @Override
    public List<String> getMyMailPrefs() {
        return notifyService.getMailPrefs(SecurityUtils.requireUserId());
    }

    @Override
    public void saveMyMailPrefs(List<String> eventTypes) {
        notifyService.saveMailPrefs(SecurityUtils.requireUserId(), eventTypes);
    }

    // ==================== 私有辅助 ====================

    /** 按 issue_no（聚合通知取 batch_ids 首个编号）反查 Issue ID 供前端跳转 */
    private void fillIssueIds(List<JiraNotification> rows) {
        if (CollUtil.isEmpty(rows)) {
            return;
        }
        for (JiraNotification row : rows) {
            String issueNo = StrUtil.isNotBlank(row.getIssueNo()) ? row.getIssueNo() : firstOfBatch(row.getBatchIds());
            if (StrUtil.isNotBlank(issueNo)) {
                row.setIssueId(issueMapper.selectIssueIdByNo(issueNo));
            }
        }
    }

    private static String firstOfBatch(String batchIds) {
        if (StrUtil.isBlank(batchIds)) {
            return null;
        }
        int comma = batchIds.indexOf(',');
        return comma > 0 ? batchIds.substring(0, comma) : batchIds;
    }
}
