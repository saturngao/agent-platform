package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.entity.JiraComponent;
import com.aip.platform.jira.service.IJiraComponentService;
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
 * JIRA 组件维护接口（验收缺口 G3）
 *
 * <p>组件在项目内维护，含名称、描述、默认经办人（创建 Issue 未指定经办人时兜底）。</p>
 */
@RestController
@RequestMapping("/api/jira/component")
@RequiredArgsConstructor
public class JiraComponentController {

    private final IJiraComponentService componentService;

    /**
     * 项目内组件列表（含默认经办人姓名）
     */
    @GetMapping({"", "/list"})
    public R<List<JiraComponent>> list(@RequestParam("projectId") Long projectId) {
        return R.ok(componentService.selectComponents(projectId));
    }

    /**
     * 新增组件（项目内名称唯一；默认经办人存在性校验）
     */
    @PreAuthorize("@permissionChecker.has('jira:component:add')")
    @PostMapping({"", "/add"})
    public R<JiraComponent> add(@RequestBody JiraComponent component) {
        componentService.insertComponent(component);
        return R.ok("新增成功", component);
    }

    /**
     * 编辑组件（名称/描述/默认经办人）
     */
    @PreAuthorize("@permissionChecker.has('jira:component:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraComponent component) {
        componentService.updateComponent(component);
        return R.ok();
    }

    /**
     * 批量删除组件（引用其的 Issue 置空组件归属）
     */
    @PreAuthorize("@permissionChecker.has('jira:component:remove')")
    @DeleteMapping({"/{ids}", "/remove/{ids}"})
    public R<Void> remove(@PathVariable("ids") List<Long> ids) {
        componentService.deleteComponents(ids);
        return R.ok();
    }
}
