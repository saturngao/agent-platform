package com.aip.platform.pm.controller;

import com.aip.platform.common.R;
import com.aip.platform.pm.dto.BacklogReorderDTO;
import com.aip.platform.pm.dto.IssueCreateDTO;
import com.aip.platform.pm.dto.IssueQueryDTO;
import com.aip.platform.pm.dto.IssueUpdateDTO;
import com.aip.platform.pm.entity.PmIssue;
import com.aip.platform.pm.service.IIssueService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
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
 * 项目管理-议题接口
 */
@RestController
@RequestMapping("/api/pm/issue")
@RequiredArgsConstructor
public class IssueController {

    private final IIssueService issueService;

    @GetMapping({"", "/list"})
    public R<List<PmIssue>> list(IssueQueryDTO query) {
        return R.ok(issueService.listIssues(query));
    }

    @GetMapping("/{issueId}")
    public R<PmIssue> detail(@PathVariable("issueId") Long issueId) {
        return R.ok(issueService.getIssue(issueId));
    }

    @PreAuthorize("@permissionChecker.has('pm:issue:add')")
    @PostMapping({"", "/add"})
    public R<Long> add(@RequestBody IssueCreateDTO dto) {
        return R.ok(issueService.createIssue(dto));
    }

    @PreAuthorize("@permissionChecker.has('pm:issue:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody IssueUpdateDTO dto) {
        issueService.updateIssue(dto);
        return R.ok();
    }

    @PreAuthorize("@permissionChecker.has('pm:issue:edit')")
    @PostMapping("/backlog/reorder")
    public R<Void> reorderBacklog(@RequestBody BacklogReorderDTO dto) {
        issueService.reorderBacklog(dto);
        return R.ok();
    }

    @PreAuthorize("@permissionChecker.has('pm:issue:edit')")
    @PutMapping("/{issueId}/status")
    public R<Void> moveStatus(@PathVariable("issueId") Long issueId,
                              @RequestParam("status") String status) {
        issueService.moveStatus(issueId, status);
        return R.ok();
    }
}
