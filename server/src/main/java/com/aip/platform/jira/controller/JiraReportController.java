package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.service.IJiraReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * JIRA 报表接口（任务组 10，spec reporting）
 *
 * <p>查询仅需登录（结果经 Issue 数据权限过滤）；实时查询聚合不落中间表。</p>
 */
@RestController
@RequestMapping("/api/jira/report")
@RequiredArgsConstructor
public class JiraReportController {

    private final IJiraReportService reportService;

    /**
     * 项目仪表盘：query {projectId?, beginDate?, endDate?}
     * → {total, category[{category,name,value}], byAssignee[{name,value}],
     *    byPriority[{name,value}], trend{dates,created,done}}
     */
    @GetMapping("/dashboard")
    public R<Map<String, Object>> dashboard(@RequestParam(value = "projectId", required = false) Long projectId,
                                            @RequestParam(value = "beginDate", required = false) String beginDate,
                                            @RequestParam(value = "endDate", required = false) String endDate) {
        return R.ok(reportService.dashboard(projectId, beginDate, endDate));
    }

    /**
     * Sprint 燃尽图：query {sprintId, metric=COUNT|HOURS, skipWeekend}
     * → {sprint, metric, dates, actual, ideal, total}；Sprint 关闭后数据固定
     */
    @GetMapping("/burndown")
    public R<Map<String, Object>> burndown(@RequestParam("sprintId") Long sprintId,
                                           @RequestParam(value = "metric", required = false) String metric,
                                           @RequestParam(value = "skipWeekend", required = false) Boolean skipWeekend) {
        return R.ok(reportService.burndown(sprintId, metric, skipWeekend));
    }

    /**
     * 速度图：query {projectId, count?, metric=COUNT|HOURS}
     * → {metric, sprints[{...,value}], average, enough}（enough=false 时前端显示占位提示）
     */
    @GetMapping("/velocity")
    public R<Map<String, Object>> velocity(@RequestParam("projectId") Long projectId,
                                           @RequestParam(value = "count", required = false) Integer count,
                                           @RequestParam(value = "metric", required = false) String metric) {
        return R.ok(reportService.velocity(projectId, count, metric));
    }

    /**
     * 累计流图：query {projectId?, beginDate?, endDate?}（默认近 30 天，上限 366 天）
     * → {beginDate, endDate, dates, TODO[], DOING[], DONE[]}
     */
    @GetMapping("/cumulative")
    public R<Map<String, Object>> cumulative(@RequestParam(value = "projectId", required = false) Long projectId,
                                             @RequestParam(value = "beginDate", required = false) String beginDate,
                                             @RequestParam(value = "endDate", required = false) String endDate) {
        return R.ok(reportService.cumulative(projectId, beginDate, endDate));
    }
}
