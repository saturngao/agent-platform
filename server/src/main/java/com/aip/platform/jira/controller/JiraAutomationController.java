package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.automation.JiraAutomationService;
import com.aip.platform.jira.entity.JiraAutomationRule;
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
 * JIRA 自动化规则接口（spec workflow-automation；写操作需 jira:automation:edit）
 */
@RestController
@RequestMapping("/api/jira/automation")
@RequiredArgsConstructor
public class JiraAutomationController {

    private final JiraAutomationService automationService;

    /**
     * 项目规则列表
     */
    @PreAuthorize("@permissionChecker.has('jira:automation:edit')")
    @GetMapping({"", "/list"})
    public R<List<JiraAutomationRule>> list(@RequestParam("projectId") Long projectId) {
        return R.ok(automationService.listRules(projectId));
    }

    /**
     * 新增规则
     */
    @PreAuthorize("@permissionChecker.has('jira:automation:edit')")
    @PostMapping({"", "/add"})
    public R<JiraAutomationRule> add(@RequestBody JiraAutomationRule rule) {
        return R.ok("新增成功", automationService.insertRule(rule));
    }

    /**
     * 修改规则（名称/条件/动作）
     */
    @PreAuthorize("@permissionChecker.has('jira:automation:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraAutomationRule rule) {
        automationService.updateRule(rule);
        return R.ok();
    }

    /**
     * 启停规则
     */
    @PreAuthorize("@permissionChecker.has('jira:automation:edit')")
    @PutMapping({"/enable/{ruleId}/{enabled}", "/toggle/{ruleId}/{enabled}"})
    public R<Void> enable(@PathVariable("ruleId") Long ruleId, @PathVariable("enabled") boolean enabled) {
        automationService.toggleRule(ruleId, enabled);
        return R.ok();
    }

    /**
     * 批量删除规则
     */
    @PreAuthorize("@permissionChecker.has('jira:automation:edit')")
    @DeleteMapping({"/{ids}", "/remove/{ids}"})
    public R<Void> remove(@PathVariable("ids") List<Long> ids) {
        automationService.deleteRules(ids);
        return R.ok();
    }
}
