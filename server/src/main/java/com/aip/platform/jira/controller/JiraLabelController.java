package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.entity.JiraLabel;
import com.aip.platform.jira.service.IJiraLabelService;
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
 * JIRA 标签维护接口（验收缺口 G2）
 *
 * <p>标签在项目内维护（名称唯一）；删除后从所有 Issue 移除，Issue 本身不受影响。</p>
 */
@RestController
@RequestMapping("/api/jira/label")
@RequiredArgsConstructor
public class JiraLabelController {

    private final IJiraLabelService labelService;

    /**
     * 项目内标签列表（Issue 表单标签下拉同一数据源）
     */
    @GetMapping({"", "/list"})
    public R<List<JiraLabel>> list(@RequestParam("projectId") Long projectId) {
        return R.ok(labelService.selectLabels(projectId));
    }

    /**
     * 新增标签（项目内名称唯一）
     */
    @PreAuthorize("@permissionChecker.has('jira:label:add')")
    @PostMapping({"", "/add"})
    public R<JiraLabel> add(@RequestBody JiraLabel label) {
        labelService.insertLabel(label);
        return R.ok("新增成功", label);
    }

    /**
     * 编辑标签（名称/颜色）
     */
    @PreAuthorize("@permissionChecker.has('jira:label:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraLabel label) {
        labelService.updateLabel(label);
        return R.ok();
    }

    /**
     * 批量删除标签（从所有 Issue 的标签中移除）
     */
    @PreAuthorize("@permissionChecker.has('jira:label:remove')")
    @DeleteMapping({"/{ids}", "/remove/{ids}"})
    public R<Void> remove(@PathVariable("ids") List<Long> ids) {
        labelService.deleteLabels(ids);
        return R.ok();
    }
}
