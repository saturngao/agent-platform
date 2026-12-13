package com.aip.platform.jira.service;

import com.aip.platform.jira.entity.JiraWatcher;

import java.util.List;
import java.util.Map;

/**
 * JIRA Issue 关注者服务
 */
public interface IJiraWatcherService {

    /**
     * 关注者列表（受 Issue 数据权限约束）
     *
     * @return {watchers: [...], watching: 当前用户是否已关注}
     */
    Map<String, Object> selectIssueWatchers(Long issueId);

    /** 手动关注（需 Issue 可见；重复关注幂等） */
    int watch(Long issueId);

    /** 取消关注（逻辑删除，重新关注走复活） */
    int unwatch(Long issueId);

    /** 自动关注（Issue 创建时报告人/经办人、指派变更时新经办人；幂等） */
    void autoWatch(Long issueId, Long userId);
}
