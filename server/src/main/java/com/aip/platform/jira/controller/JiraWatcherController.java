package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.service.IJiraWatcherService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * JIRA Issue 关注者接口
 *
 * <p>手动关注/取关对任意可见 Issue 生效（登录即可）；报告人与经办人自动关注由
 * Issue 创建/指派变更链路完成。</p>
 */
@RestController
@RequestMapping("/api/jira/watcher")
@RequiredArgsConstructor
public class JiraWatcherController {

    private final IJiraWatcherService watcherService;

    /**
     * 关注者列表 + 当前用户是否已关注：{watchers: [...], watching: bool}
     */
    @GetMapping("/{issueId}")
    public R<Map<String, Object>> list(@PathVariable("issueId") Long issueId) {
        return R.ok(watcherService.selectIssueWatchers(issueId));
    }

    /**
     * 关注（幂等）
     */
    @PostMapping("/{issueId}")
    public R<Void> watch(@PathVariable("issueId") Long issueId) {
        watcherService.watch(issueId);
        return R.ok("已关注");
    }

    /**
     * 取消关注
     */
    @DeleteMapping("/{issueId}")
    public R<Void> unwatch(@PathVariable("issueId") Long issueId) {
        watcherService.unwatch(issueId);
        return R.ok("已取消关注");
    }
}
