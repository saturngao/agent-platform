package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.entity.JiraSprint;
import com.aip.platform.jira.service.IJiraSprintService;
import com.aip.platform.jira.vo.JiraSprintCloseVO;
import com.aip.platform.jira.vo.JiraSprintPlanVO;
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
 * JIRA Sprint 接口（生命周期 / 规划）
 *
 * <p>查询走登录态 + 项目数据权限；创建/编辑/启动/关闭/删除需 {@code jira:sprint:edit}；
 * Sprint 规划（移入/移出）不设按钮权限门槛，由服务内按 spec 细化
 * （进行中移出需 jira:sprint:edit，其余按项目成员可写校验）。</p>
 */
@RestController
@RequestMapping("/api/jira/sprint")
@RequiredArgsConstructor
public class JiraSprintController {

    private final IJiraSprintService sprintService;

    /**
     * 项目 Sprint 列表（新→旧，含 Issue/未完成统计）
     */
    @GetMapping({"", "/list"})
    public R<List<JiraSprint>> list(@RequestParam("projectId") Long projectId) {
        return R.ok(sprintService.selectSprints(projectId));
    }

    /**
     * Sprint 详情
     */
    @GetMapping("/{sprintId}")
    public R<JiraSprint> detail(@PathVariable("sprintId") Long sprintId) {
        return R.ok(sprintService.requireSprint(sprintId));
    }

    /**
     * 创建 Sprint
     */
    @PreAuthorize("@permissionChecker.has('jira:sprint:edit')")
    @PostMapping({"", "/add"})
    public R<JiraSprint> add(@RequestBody JiraSprint sprint) {
        sprintService.insertSprint(sprint);
        return R.ok("新增成功", sprint);
    }

    /**
     * 编辑 Sprint（已关闭不可修改）
     */
    @PreAuthorize("@permissionChecker.has('jira:sprint:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraSprint sprint) {
        sprintService.updateSprint(sprint);
        return R.ok();
    }

    /**
     * 删除 Sprint（仅未启动；Issue 移回 Backlog）
     */
    @PreAuthorize("@permissionChecker.has('jira:sprint:edit')")
    @DeleteMapping({"/{sprintId}", "/remove/{sprintId}"})
    public R<Void> remove(@PathVariable("sprintId") Long sprintId) {
        sprintService.deleteSprint(sprintId);
        return R.ok();
    }

    /**
     * 启动 Sprint（须已设置起止日期；项目单活跃约束）
     */
    @PreAuthorize("@permissionChecker.has('jira:sprint:edit')")
    @PutMapping("/start/{sprintId}")
    public R<Void> start(@PathVariable("sprintId") Long sprintId) {
        sprintService.startSprint(sprintId);
        return R.ok();
    }

    /**
     * 关闭 Sprint（未完成 Issue 移回 Backlog 或移入指定 Sprint）
     */
    @PreAuthorize("@permissionChecker.has('jira:sprint:edit')")
    @PutMapping("/close/{sprintId}")
    public R<Void> close(@PathVariable("sprintId") Long sprintId,
                         @RequestBody(required = false) JiraSprintCloseVO body) {
        sprintService.closeSprint(sprintId, body == null ? "BACKLOG" : body.getMoveTo());
        return R.ok();
    }

    /**
     * Sprint 规划：Issue 移入/移出（action=ADD/REMOVE）
     */
    @PutMapping("/plan")
    public R<Integer> plan(@RequestBody JiraSprintPlanVO body) {
        if (body == null || body.getSprintId() == null) {
            return R.fail("Sprint 不能为空");
        }
        boolean add = !"REMOVE".equalsIgnoreCase(body.getAction() == null ? "" : body.getAction().trim());
        return R.ok(sprintService.planIssues(body.getSprintId(), body.getIssueIds(), add));
    }
}
