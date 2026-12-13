package com.aip.platform.jira.service.impl;

import cn.hutool.core.collection.CollUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraWatcher;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraWatcherMapper;
import com.aip.platform.jira.service.IJiraWatcherService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JIRA Issue 关注者实现
 *
 * <p>报告人与经办人在 Issue 创建/指派变更时自动关注（{@code JiraIssueServiceImpl} 调
 * {@link #autoWatch}）；手动关注/取关对任意可见 Issue 生效；
 * uk(issue_id,user_id) 与逻辑删除共存，重新关注走行复活。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraWatcherServiceImpl implements IJiraWatcherService {

    private final JiraWatcherMapper watcherMapper;
    private final JiraIssueMapper issueMapper;

    @Override
    public Map<String, Object> selectIssueWatchers(Long issueId) {
        requireVisibleIssue(issueId);
        List<JiraWatcher> watchers = watcherMapper.selectWatchers(issueId);
        Long userId = SecurityUtils.getUserId();
        boolean watching = watchers.stream().anyMatch(w -> userId != null && userId.equals(w.getUserId()));
        Map<String, Object> data = new LinkedHashMap<>(2);
        data.put("watchers", watchers);
        data.put("watching", watching);
        return data;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int watch(Long issueId) {
        requireVisibleIssue(issueId);
        return upsert(issueId, SecurityUtils.getUserId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int unwatch(Long issueId) {
        if (issueId == null) {
            throw new BusinessException("Issue ID 不能为空");
        }
        Long userId = SecurityUtils.getUserId();
        JiraWatcher existing = watcherMapper.selectAny(issueId, userId);
        if (existing == null || existing.getDelFlag() != 0) {
            throw new BusinessException("尚未关注该 Issue");
        }
        return watcherMapper.deleteById(existing.getWatcherId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void autoWatch(Long issueId, Long userId) {
        if (issueId == null || userId == null) {
            return;
        }
        upsert(issueId, userId);
    }

    // ==================== 私有辅助 ====================

    /** 幂等关注：已关注返回 0；存在已取关行则复活；否则插入 */
    private int upsert(Long issueId, Long userId) {
        JiraWatcher existing = watcherMapper.selectAny(issueId, userId);
        if (existing != null) {
            if (existing.getDelFlag() != 0) {
                return watcherMapper.resurrect(existing.getWatcherId());
            }
            return 0;
        }
        JiraWatcher watcher = new JiraWatcher();
        watcher.setIssueId(issueId);
        watcher.setUserId(userId);
        return watcherMapper.insert(watcher);
    }

    /** Issue 可见性（三参数数据权限；不可见视同不存在） */
    private void requireVisibleIssue(Long issueId) {
        if (issueId == null) {
            throw new BusinessException("Issue ID 不能为空");
        }
        JiraIssue q = new JiraIssue();
        q.setIssueId(issueId);
        List<JiraIssue> rows = issueMapper.selectIssueList(q,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        if (CollUtil.isEmpty(rows)) {
            throw new BusinessException("Issue 不存在或已被删除");
        }
    }
}
