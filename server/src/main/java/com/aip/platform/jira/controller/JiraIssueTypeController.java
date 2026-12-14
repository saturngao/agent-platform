package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.entity.JiraIssueType;
import com.aip.platform.jira.service.IJiraIssueTypeService;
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
 * JIRA Issue 类型维护接口（验收缺口 G5）
 *
 * <p>类型可在项目内新增与停用；停用后不出现在新建 Issue 的类型下拉（既有 Issue 不受影响）。</p>
 */
@RestController
@RequestMapping("/api/jira/issue-type")
@RequiredArgsConstructor
public class JiraIssueTypeController {

    private final IJiraIssueTypeService typeService;

    /**
     * 项目内类型列表（含已停用，按 sort；供管理页展示）
     */
    @GetMapping({"", "/list"})
    public R<List<JiraIssueType>> list(@RequestParam("projectId") Long projectId) {
        return R.ok(typeService.selectTypes(projectId));
    }

    /**
     * 新增类型（项目内名称唯一）
     */
    @PreAuthorize("@permissionChecker.has('jira:type:add')")
    @PostMapping({"", "/add"})
    public R<JiraIssueType> add(@RequestBody JiraIssueType type) {
        typeService.insertType(type);
        return R.ok("新增成功", type);
    }

    /**
     * 编辑类型（名称/图标/颜色/子任务/启用/排序）
     */
    @PreAuthorize("@permissionChecker.has('jira:type:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraIssueType type) {
        typeService.updateType(type);
        return R.ok();
    }

    /**
     * 批量删除类型（被 Issue 或字段绑定引用时拒绝）
     */
    @PreAuthorize("@permissionChecker.has('jira:type:remove')")
    @DeleteMapping({"/{ids}", "/remove/{ids}"})
    public R<Void> remove(@PathVariable("ids") List<Long> ids) {
        typeService.deleteTypes(ids);
        return R.ok();
    }
}
