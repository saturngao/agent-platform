package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.entity.JiraField;
import com.aip.platform.jira.entity.JiraFieldBinding;
import com.aip.platform.jira.entity.JiraFieldOption;
import com.aip.platform.jira.service.IJiraFieldService;
import com.aip.platform.jira.vo.JiraFieldValueVO;
import lombok.Data;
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
 * JIRA 自定义字段接口
 *
 * <p>REST 双映射兼容前端：{@code ""} 与 {@code /list}、{@code /add}、{@code /edit}、
 * {@code /remove/{ids}} 均可访问；选项与绑定为子资源。</p>
 */
@RestController
@RequestMapping("/api/jira/field")
@RequiredArgsConstructor
public class JiraFieldController {

    private final IJiraFieldService fieldService;

    /**
     * 字段列表（含选项与类型绑定，设置页用）
     */
    @PreAuthorize("@permissionChecker.has('jira:field:list')")
    @GetMapping({"", "/list"})
    public R<List<JiraField>> list(@RequestParam(value = "projectId", required = false) Long projectId) {
        return R.ok(fieldService.selectFields(projectId));
    }

    /**
     * Issue 表单字段（按项目 + Issue 类型，含必填/默认值/选项；供创建/编辑表单动态渲染）
     */
    @GetMapping("/form")
    public R<List<JiraFieldValueVO>> form(@RequestParam("projectId") Long projectId,
                                          @RequestParam("issueTypeId") Long issueTypeId) {
        return R.ok(fieldService.formFields(projectId, issueTypeId));
    }

    /**
     * 新增字段（键全局唯一、选项按提交顺序保存）
     */
    @PreAuthorize("@permissionChecker.has('jira:field:add')")
    @PostMapping({"", "/add"})
    public R<JiraField> add(@RequestBody JiraField field) {
        fieldService.insertField(field);
        return R.ok("新增成功", field);
    }

    /**
     * 修改字段（仅名称/说明/启停；键与类型不可变）
     */
    @PreAuthorize("@permissionChecker.has('jira:field:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraField field) {
        fieldService.updateField(field);
        return R.ok();
    }

    /**
     * 批量删除字段（级联删除选项、绑定与值）
     */
    @PreAuthorize("@permissionChecker.has('jira:field:remove')")
    @DeleteMapping({"/{ids}", "/remove/{ids}"})
    public R<Void> remove(@PathVariable("ids") List<Long> ids) {
        fieldService.deleteFields(ids);
        return R.ok();
    }

    /**
     * 新增选项
     */
    @PreAuthorize("@permissionChecker.has('jira:field:edit')")
    @PostMapping({"/option", "/option/add"})
    public R<JiraFieldOption> addOption(@RequestBody JiraFieldOption option) {
        fieldService.insertOption(option);
        return R.ok("新增成功", option);
    }

    /**
     * 修改选项值
     */
    @PreAuthorize("@permissionChecker.has('jira:field:edit')")
    @PutMapping("/option")
    public R<Void> editOption(@RequestBody JiraFieldOption option) {
        fieldService.updateOption(option);
        return R.ok();
    }

    /**
     * 删除选项（被 Issue 引用时拒绝）
     */
    @PreAuthorize("@permissionChecker.has('jira:field:remove')")
    @DeleteMapping("/option/{optionId}")
    public R<Void> removeOption(@PathVariable("optionId") Long optionId) {
        fieldService.deleteOption(optionId);
        return R.ok();
    }

    /**
     * 保存字段在某项目的全部类型绑定（整组替换）
     */
    @PreAuthorize("@permissionChecker.has('jira:field:edit')")
    @PutMapping("/binding")
    public R<Void> saveBindings(@RequestBody BindingPayload payload) {
        fieldService.saveBindings(payload.getFieldId(), payload.getProjectId(), payload.getBindings());
        return R.ok();
    }

    /**
     * 绑定保存请求体
     */
    @Data
    public static class BindingPayload {
        private Long fieldId;
        private Long projectId;
        private List<JiraFieldBinding> bindings;
    }
}
