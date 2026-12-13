package com.aip.platform.pm.controller;

import com.aip.platform.common.R;
import com.aip.platform.pm.dto.SprintCreateDTO;
import com.aip.platform.pm.entity.PmSprint;
import com.aip.platform.pm.service.ISprintService;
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
 * 项目管理-Sprint 接口
 */
@RestController
@RequestMapping("/api/pm/sprint")
@RequiredArgsConstructor
public class SprintController {

    private final ISprintService sprintService;

    @GetMapping
    public R<List<PmSprint>> list(@RequestParam(value = "projectId", required = false) Long projectId) {
        return R.ok(sprintService.listSprints(projectId));
    }

    @GetMapping("/{sprintId}")
    public R<PmSprint> detail(@PathVariable("sprintId") Long sprintId) {
        return R.ok(sprintService.getSprint(sprintId));
    }

    @PreAuthorize("@permissionChecker.has('pm:sprint:add')")
    @PostMapping({"", "/add"})
    public R<Long> add(@RequestBody SprintCreateDTO dto) {
        return R.ok(sprintService.createSprint(dto));
    }

    @PreAuthorize("@permissionChecker.has('pm:sprint:edit')")
    @PutMapping("/{sprintId}/start")
    public R<Void> start(@PathVariable("sprintId") Long sprintId) {
        sprintService.startSprint(sprintId);
        return R.ok();
    }

    @PreAuthorize("@permissionChecker.has('pm:sprint:complete')")
    @PutMapping("/{sprintId}/complete")
    public R<Void> complete(@PathVariable("sprintId") Long sprintId) {
        sprintService.completeSprint(sprintId);
        return R.ok();
    }

    @PreAuthorize("@permissionChecker.has('pm:issue:edit')")
    @PostMapping("/{sprintId}/issue/{issueId}")
    public R<Void> addIssue(@PathVariable("sprintId") Long sprintId, @PathVariable("issueId") Long issueId) {
        sprintService.addIssue(sprintId, issueId);
        return R.ok();
    }

    @PreAuthorize("@permissionChecker.has('pm:issue:edit')")
    @DeleteMapping("/issue/{issueId}")
    public R<Void> removeIssue(@PathVariable("issueId") Long issueId) {
        sprintService.removeIssue(issueId);
        return R.ok();
    }
}
