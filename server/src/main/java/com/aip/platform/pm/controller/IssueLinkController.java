package com.aip.platform.pm.controller;

import com.aip.platform.common.R;
import com.aip.platform.pm.dto.IssueLinkCreateDTO;
import com.aip.platform.pm.entity.PmIssueLink;
import com.aip.platform.pm.service.IIssueLinkService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 项目管理-议题关联接口
 */
@RestController
@RequestMapping("/api/pm/issue/link")
@RequiredArgsConstructor
public class IssueLinkController {

    private final IIssueLinkService issueLinkService;

    @PreAuthorize("@permissionChecker.has('pm:issue:edit')")
    @PostMapping({"", "/add"})
    public R<Long> add(@RequestBody IssueLinkCreateDTO dto) {
        return R.ok(issueLinkService.createLink(dto));
    }

    @GetMapping("/{issueId}")
    public R<List<PmIssueLink>> list(@PathVariable("issueId") Long issueId) {
        return R.ok(issueLinkService.listLinks(issueId));
    }
}
