package com.aip.platform.jira.service;

import java.util.Map;

/**
 * JIRA 报表服务（任务组 10，spec reporting）
 *
 * <p>口径：实时查询聚合（不落中间表）；被逻辑删除的 Issue 不计入任何图表；
 * 数据范围遵守 Issue 数据权限（超管全量 / 成员项目内 / 非成员仅被指派）。</p>
 */
public interface IJiraReportService {

    /**
     * 项目仪表盘：状态类别分布（环形）+ 按经办人分布 + 按优先级分布 + 周期内新增/完成趋势（折线）
     *
     * @param projectId 项目（可空 = 全部可见项目）
     * @param beginDate 趋势起始 yyyy-MM-dd（默认近 14 天）
     * @param endDate   趋势结束 yyyy-MM-dd（默认今天）
     */
    Map<String, Object> dashboard(Long projectId, String beginDate, String endDate);

    /**
     * Sprint 燃尽图：横轴 Sprint 天（可跳过周末），纵轴剩余工作量；理想线 + 实际线；
     * 已关闭 Sprint 的时间轴截至关闭，数据固定不再变
     *
     * @param metric      COUNT（Issue 数，默认）/ HOURS（预估工时合计）
     * @param skipWeekend true 时横轴跳过周六周日
     */
    Map<String, Object> burndown(Long sprintId, String metric, Boolean skipWeekend);

    /**
     * 速度图：最近 N 个（默认 6）已关闭 Sprint 的完成量 + 平均线；少于 2 个 Sprint 时返回占位提示标记
     *
     * @param metric COUNT（Issue 数，默认）/ HOURS（预估工时合计）
     */
    Map<String, Object> velocity(Long projectId, Integer count, String metric);

    /**
     * 累计流图：按日回放各状态类别的 Issue 数量（堆叠面积），时间范围可选（默认近 30 天，上限 366 天）
     */
    Map<String, Object> cumulative(Long projectId, String beginDate, String endDate);
}
