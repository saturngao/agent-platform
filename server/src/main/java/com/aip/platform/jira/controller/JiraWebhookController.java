package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.automation.JiraWebhookService;
import com.aip.platform.jira.entity.JiraWebhook;
import com.aip.platform.jira.entity.JiraWebhookLog;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * JIRA Webhook 接口（spec workflow-automation；写操作需 jira:webhook:edit）
 */
@RestController
@RequestMapping("/api/jira/webhook")
@RequiredArgsConstructor
public class JiraWebhookController {

    private final JiraWebhookService webhookService;

    /**
     * 项目 webhook 列表
     */
    @PreAuthorize("@permissionChecker.has('jira:webhook:edit')")
    @GetMapping({"", "/list"})
    public R<List<JiraWebhook>> list(@RequestParam("projectId") Long projectId) {
        return R.ok(webhookService.listWebhooks(projectId));
    }

    /**
     * 投递日志（最近 50 条）
     */
    @PreAuthorize("@permissionChecker.has('jira:webhook:edit')")
    @GetMapping("/log")
    public R<List<JiraWebhookLog>> logs(@RequestParam("webhookId") Long webhookId) {
        return R.ok(webhookService.listLogs(webhookId));
    }

    /**
     * 注册 webhook
     */
    @PreAuthorize("@permissionChecker.has('jira:webhook:edit')")
    @PostMapping({"", "/add"})
    public R<JiraWebhook> add(@RequestBody JiraWebhook webhook) {
        return R.ok("新增成功", webhookService.insertWebhook(webhook));
    }

    /**
     * 修改 webhook（URL/密钥/订阅事件）
     */
    @PreAuthorize("@permissionChecker.has('jira:webhook:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraWebhook webhook) {
        webhookService.updateWebhook(webhook);
        return R.ok();
    }

    /**
     * 启停 webhook
     */
    @PreAuthorize("@permissionChecker.has('jira:webhook:edit')")
    @PutMapping({"/enable/{webhookId}/{enabled}", "/toggle/{webhookId}/{enabled}"})
    public R<Void> enable(@PathVariable("webhookId") Long webhookId, @PathVariable("enabled") boolean enabled) {
        webhookService.toggleWebhook(webhookId, enabled);
        return R.ok();
    }

    /**
     * 批量删除 webhook
     */
    @PreAuthorize("@permissionChecker.has('jira:webhook:edit')")
    @DeleteMapping({"/{ids}", "/remove/{ids}"})
    public R<Void> remove(@PathVariable("ids") List<Long> ids) {
        webhookService.deleteWebhooks(ids);
        return R.ok();
    }
}
