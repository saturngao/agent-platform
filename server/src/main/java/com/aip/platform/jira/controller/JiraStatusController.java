package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.entity.JiraStatus;
import com.aip.platform.jira.service.IJiraStatusService;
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
 * JIRA 状态维护接口（验收缺口 G6）
 *
 * <p>项目维护自己的状态集（名称唯一、类别 TODO/DOING/DONE、可排序）；
 * 报表/看板按类别聚合的读取侧逻辑已验收。</p>
 */
@RestController
@RequestMapping("/api/jira/status")
@RequiredArgsConstructor
public class JiraStatusController {

    private final IJiraStatusService statusService;

    /**
     * 项目内状态列表（按 sort）
     */
    @GetMapping({"", "/list"})
    public R<List<JiraStatus>> list(@RequestParam("projectId") Long projectId) {
        return R.ok(statusService.selectStatuses(projectId));
    }

    /**
     * 新增状态（项目内名称唯一；类别校验）
     */
    @PreAuthorize("@permissionChecker.has('jira:status:add')")
    @PostMapping({"", "/add"})
    public R<JiraStatus> add(@RequestBody JiraStatus status) {
        statusService.insertStatus(status);
        return R.ok("新增成功", status);
    }

    /**
     * 编辑状态（名称/类别/排序）
     */
    @PreAuthorize("@permissionChecker.has('jira:status:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraStatus status) {
        statusService.updateStatus(status);
        return R.ok();
    }

    /**
     * 批量删除状态（被 Issue/转迁规则/看板列引用时拒绝）
     */
    @PreAuthorize("@permissionChecker.has('jira:status:remove')")
    @DeleteMapping({"/{ids}", "/remove/{ids}"})
    public R<Void> remove(@PathVariable("ids") List<Long> ids) {
        statusService.deleteStatuses(ids);
        return R.ok();
    }
}
