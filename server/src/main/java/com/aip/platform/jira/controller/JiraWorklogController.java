package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.entity.JiraWorklog;
import com.aip.platform.jira.service.IJiraWorklogService;
import com.aip.platform.jira.vo.JiraWorklogQuery;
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

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JIRA 工时接口（任务组 9）
 *
 * <p>查询登录即可（结果经 Issue 数据权限过滤）；登记/编辑需 {@code jira:worklog:edit}、
 * 删除需 {@code jira:worklog:remove}、同步开关读写复用工时按钮权限（无独立菜单按钮）。</p>
 */
@RestController
@RequestMapping("/api/jira/worklog")
@RequiredArgsConstructor
public class JiraWorklogController {

    private final IJiraWorklogService worklogService;

    /**
     * 某 Issue 的工时列表与汇总（{issueNo, estimateHours, remainingHours, totalHours, logs}）
     */
    @GetMapping({"", "/list"})
    public R<Map<String, Object>> list(@RequestParam("issueId") Long issueId) {
        return R.ok(worklogService.selectIssueWorklogs(issueId));
    }

    /**
     * 登记工时（body：issueId、workDate、hoursSpent、note 必填；remainingAfter 可选手动确认/调整）
     */
    @PreAuthorize("@permissionChecker.has('jira:worklog:edit')")
    @PostMapping({"", "/add"})
    public R<JiraWorklog> add(@RequestBody JiraWorklog worklog) {
        return R.ok("登记成功", worklogService.addWorklog(worklog));
    }

    /**
     * 编辑登记（body：worklogId、workDate、hoursSpent、note、remainingAfter；重算差额）
     */
    @PreAuthorize("@permissionChecker.has('jira:worklog:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraWorklog worklog) {
        worklogService.editWorklog(worklog);
        return R.ok("修改成功");
    }

    /**
     * 删除登记（逻辑删除，不计入汇总；已同步日志不反向改动）
     */
    @PreAuthorize("@permissionChecker.has('jira:worklog:remove')")
    @DeleteMapping({"/{worklogId}", "/remove/{worklogId}"})
    public R<Void> remove(@PathVariable("worklogId") Long worklogId) {
        worklogService.removeWorklog(worklogId);
        return R.ok("删除成功");
    }

    /**
     * 工时报表：query {projectId, sprintId, assigneeId, issueId, beginDate, endDate}
     * → {rows, count, totalHours, byDay, byUser}（人员维度按归属 Issue 经办人聚合）
     */
    @GetMapping("/report")
    public R<Map<String, Object>> report(JiraWorklogQuery query) {
        return R.ok(worklogService.selectReport(query));
    }

    /**
     * 同步开关状态：{enabled}（系统参数 jira.worklog.sync，默认关）
     */
    @GetMapping("/sync-status")
    public R<Map<String, Object>> syncStatus() {
        Map<String, Object> data = new LinkedHashMap<>(1);
        data.put("enabled", worklogService.isSyncEnabled());
        return R.ok(data);
    }

    /**
     * 设置同步开关（body：{enabled: true/false}；关闭期间产生的登记不回补）
     */
    @PreAuthorize("@permissionChecker.has('jira:worklog:edit')")
    @PutMapping("/sync-status")
    public R<Void> setSyncStatus(@RequestBody Map<String, Object> body) {
        Object value = body == null ? null : body.get("enabled");
        worklogService.setSyncEnabled(Boolean.parseBoolean(String.valueOf(value)));
        return R.ok("设置成功");
    }
}
