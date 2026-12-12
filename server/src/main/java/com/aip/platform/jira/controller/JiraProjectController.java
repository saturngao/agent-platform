package com.aip.platform.jira.controller;

import com.aip.platform.common.PageResult;
import com.aip.platform.common.R;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.entity.JiraProjectMember;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.system.vo.PageParam;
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
 * JIRA 项目接口
 *
 * <p>REST 双映射兼容前端：{@code ""} 与 {@code /list}、{@code /add}、{@code /edit}、{@code /remove/{ids}} 均可访问。</p>
 */
@RestController
@RequestMapping("/api/jira/project")
@RequiredArgsConstructor
public class JiraProjectController {

    private final IJiraProjectService projectService;

    /**
     * 项目列表（分页）
     */
    @GetMapping({"", "/list"})
    public R<PageResult<JiraProject>> list(JiraProject project, PageParam query) {
        return R.ok(projectService.selectPage(query, project));
    }

    /**
     * 项目下拉（不分页）
     */
    @GetMapping("/all")
    public R<List<JiraProject>> all(JiraProject project) {
        return R.ok(projectService.selectList(project));
    }

    /**
     * 项目详情（含成员数）
     */
    @GetMapping("/{projectId}")
    public R<JiraProject> detail(@PathVariable("projectId") Long projectId) {
        return R.ok(projectService.selectById(projectId));
    }

    /**
     * 新增项目（预置类型/状态，创建者为项目管理员）
     */
    @PreAuthorize("@permissionChecker.has('jira:project:add')")
    @PostMapping({"", "/add"})
    public R<JiraProject> add(@RequestBody JiraProject project) {
        projectService.insertProject(project);
        return R.ok("新增成功", project);
    }

    /**
     * 修改项目（键不可修改）
     */
    @PreAuthorize("@permissionChecker.has('jira:project:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraProject project) {
        projectService.updateProject(project);
        return R.ok();
    }

    /**
     * 批量删除项目（逻辑删除）
     */
    @PreAuthorize("@permissionChecker.has('jira:project:remove')")
    @DeleteMapping({"/{ids}", "/remove/{ids}"})
    public R<Void> remove(@PathVariable("ids") List<Long> ids) {
        projectService.deleteProjects(ids);
        return R.ok();
    }

    /**
     * 归档项目（归档后只读）
     */
    @PreAuthorize("@permissionChecker.has('jira:project:edit')")
    @PutMapping("/archive/{projectId}")
    public R<Void> archive(@PathVariable("projectId") Long projectId) {
        projectService.archive(projectId, true);
        return R.ok();
    }

    /**
     * 恢复归档项目
     */
    @PreAuthorize("@permissionChecker.has('jira:project:edit')")
    @PutMapping("/unarchive/{projectId}")
    public R<Void> unarchive(@PathVariable("projectId") Long projectId) {
        projectService.archive(projectId, false);
        return R.ok();
    }

    // ==================== 成员管理 ====================

    /**
     * 项目成员列表
     */
    @GetMapping("/member/{projectId}")
    public R<List<JiraProjectMember>> members(@PathVariable("projectId") Long projectId) {
        return R.ok(projectService.selectMembers(projectId));
    }

    /**
     * 添加项目成员
     */
    @PreAuthorize("@permissionChecker.has('jira:project:edit')")
    @PostMapping("/member")
    public R<Void> addMember(@RequestBody JiraProjectMember member) {
        projectService.insertMember(member);
        return R.ok();
    }

    /**
     * 更新成员角色
     */
    @PreAuthorize("@permissionChecker.has('jira:project:edit')")
    @PutMapping("/member")
    public R<Void> editMember(@RequestBody JiraProjectMember member) {
        projectService.updateMember(member);
        return R.ok();
    }

    /**
     * 移除项目成员
     */
    @PreAuthorize("@permissionChecker.has('jira:project:edit')")
    @DeleteMapping("/member/{memberId}")
    public R<Void> removeMember(@PathVariable("memberId") Long memberId) {
        projectService.deleteMember(memberId);
        return R.ok();
    }
}
