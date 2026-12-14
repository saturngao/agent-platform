package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.automation.JiraTransitionService;
import com.aip.platform.jira.entity.JiraTransition;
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
 * JIRA 转迁规则接口（spec workflow-automation）
 *
 * <p>规则管理需 {@code jira:workflow:edit}（D12）；可用转迁查询对项目内可见用户开放
 * （列表/详情页转迁按钮按 issue 当前状态渲染）。</p>
 */
@RestController
@RequestMapping("/api/jira/transition")
@RequiredArgsConstructor
public class JiraTransitionController {

    private final JiraTransitionService transitionService;

    /**
     * 项目转迁规则列表（含起止状态名）
     */
    @PreAuthorize("@permissionChecker.has('jira:workflow:edit')")
    @GetMapping({"", "/list"})
    public R<List<JiraTransition>> list(@RequestParam("projectId") Long projectId) {
        return R.ok(transitionService.listTransitions(projectId));
    }

    /**
     * Issue 当前状态的可用转迁（转迁按钮弹窗用）
     */
    @GetMapping("/available")
    public R<List<JiraTransition>> available(@RequestParam("issueId") Long issueId) {
        return R.ok(transitionService.availableTransitions(issueId));
    }

    /**
     * 新增规则
     */
    @PreAuthorize("@permissionChecker.has('jira:workflow:edit')")
    @PostMapping({"", "/add"})
    public R<JiraTransition> add(@RequestBody JiraTransition transition) {
        return R.ok("新增成功", transitionService.insertTransition(transition));
    }

    /**
     * 修改规则
     */
    @PreAuthorize("@permissionChecker.has('jira:workflow:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraTransition transition) {
        transitionService.updateTransition(transition);
        return R.ok();
    }

    /**
     * 批量删除规则
     */
    @PreAuthorize("@permissionChecker.has('jira:workflow:edit')")
    @DeleteMapping({"/{ids}", "/remove/{ids}"})
    public R<Void> remove(@PathVariable("ids") List<Long> ids) {
        transitionService.deleteTransitions(ids);
        return R.ok();
    }
}
