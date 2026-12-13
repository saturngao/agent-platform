package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.service.IJiraSprintService;
import com.aip.platform.jira.vo.JiraRankVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * JIRA Backlog 接口（视图与拖拽排序持久化）
 *
 * <p>Sprint 规划移入/移出走 {@code /api/jira/sprint/plan}；
 * 拖拽排序（backlog_rank 持久化）不设按钮权限门槛，服务内按项目可写校验。</p>
 */
@RestController
@RequestMapping("/api/jira/backlog")
@RequiredArgsConstructor
public class JiraBacklogController {

    private final IJiraSprintService sprintService;

    /**
     * Backlog 视图（按 backlog_rank 升序，刷新后顺序保持）
     */
    @GetMapping({"", "/list"})
    public R<List<JiraIssue>> list(@RequestParam("projectId") Long projectId) {
        return R.ok(sprintService.selectBacklog(projectId));
    }

    /**
     * Backlog 拖拽排序持久化（中值插入 + 间距耗尽整段重整）
     */
    @PutMapping("/rank")
    public R<Integer> rank(@RequestBody JiraRankVO body) {
        if (body == null || body.getIssueId() == null) {
            return R.fail("卡片不能为空");
        }
        return R.ok(sprintService.reorderBacklog(body.getIssueId(),
                body.getPrevIssueId(), body.getNextIssueId()));
    }
}
