package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.entity.JiraFilter;
import com.aip.platform.jira.service.IJiraFilterService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * JIRA 筛选器接口
 *
 * <p>REST 双映射兼容前端：{@code ""} 与 {@code /list}、{@code /add}、
 * {@code /edit}、{@code /remove/{ids}} 均可访问；保存/删除需
 * {@code jira:filter:add} / {@code jira:filter:remove} 权限（sql/jira-module.sql）。</p>
 */
@RestController
@RequestMapping("/api/jira/filter")
@RequiredArgsConstructor
public class JiraFilterController {

    private final IJiraFilterService filterService;

    /**
     * 当前用户可见的筛选器（本人创建 + 全部共享）
     */
    @GetMapping({"", "/list"})
    public R<List<JiraFilter>> list() {
        return R.ok(filterService.selectVisible());
    }

    /**
     * 保存筛选器（保存前校验 JQL）
     */
    @PreAuthorize("@permissionChecker.has('jira:filter:add')")
    @PostMapping({"", "/add"})
    public R<JiraFilter> add(@RequestBody JiraFilter filter) {
        filterService.insertFilter(filter);
        return R.ok("保存成功", filter);
    }

    /**
     * 编辑筛选器（仅创建者与超管）
     */
    @PreAuthorize("@permissionChecker.has('jira:filter:add')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraFilter filter) {
        filterService.updateFilter(filter);
        return R.ok();
    }

    /**
     * 删除筛选器（仅创建者与超管）
     */
    @PreAuthorize("@permissionChecker.has('jira:filter:remove')")
    @DeleteMapping({"/{ids}", "/remove/{ids}"})
    public R<Void> remove(@PathVariable("ids") List<Long> ids) {
        filterService.deleteFilters(ids);
        return R.ok();
    }
}
