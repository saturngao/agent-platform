package com.aip.platform.pm.controller;

import com.aip.platform.common.R;
import com.aip.platform.pm.dto.ProjectCreateDTO;
import com.aip.platform.pm.dto.ProjectMemberDTO;
import com.aip.platform.pm.dto.ProjectQueryDTO;
import com.aip.platform.pm.dto.ProjectUpdateDTO;
import com.aip.platform.pm.entity.PmProject;
import com.aip.platform.pm.service.IProjectService;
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
 * 项目管理-项目接口
 */
@RestController
@RequestMapping("/api/pm/project")
@RequiredArgsConstructor
public class ProjectController {

    private final IProjectService projectService;

    @GetMapping({"", "/list"})
    public R<List<PmProject>> list(ProjectQueryDTO query) {
        return R.ok(projectService.listMyProjects(query));
    }

    @GetMapping("/{projectId}")
    public R<PmProject> detail(@PathVariable("projectId") Long projectId) {
        return R.ok(projectService.getProject(projectId));
    }

    @PreAuthorize("@permissionChecker.has('pm:project:add')")
    @PostMapping({"", "/add"})
    public R<Long> add(@RequestBody ProjectCreateDTO dto) {
        return R.ok(projectService.createProject(dto));
    }

    @PreAuthorize("@permissionChecker.has('pm:project:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody ProjectUpdateDTO dto) {
        projectService.updateProject(dto);
        return R.ok();
    }

    @PreAuthorize("@permissionChecker.has('pm:project:remove')")
    @DeleteMapping("/{projectId}")
    public R<Void> remove(@PathVariable("projectId") Long projectId) {
        projectService.deleteProject(projectId);
        return R.ok();
    }

    @PreAuthorize("@permissionChecker.has('pm:project:edit')")
    @PostMapping("/{projectId}/member")
    public R<Void> addMember(@PathVariable("projectId") Long projectId, @RequestBody ProjectMemberDTO dto) {
        dto.setProjectId(projectId);
        projectService.addMember(dto);
        return R.ok();
    }

    @PreAuthorize("@permissionChecker.has('pm:project:edit')")
    @DeleteMapping("/{projectId}/member/{userId}")
    public R<Void> removeMember(@PathVariable("projectId") Long projectId, @PathVariable("userId") Long userId) {
        projectService.removeMember(projectId, userId);
        return R.ok();
    }
}
