package com.aip.platform.jira.service.impl;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraChangeHistory;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraSprint;
import com.aip.platform.jira.entity.JiraStatus;
import com.aip.platform.jira.mapper.JiraChangeHistoryMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraSprintMapper;
import com.aip.platform.jira.mapper.JiraStatusMapper;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.jira.service.IJiraReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * JIRA 报表实现（任务组 10，spec reporting）
 *
 * <p>全部实时查询聚合，不落中间表（design D1）。状态与 Sprint 成员的历史时点由
 * {@code jira_change_history}（「状态」/「Sprint」字段的 old/new 留痕）按日回放；
 * 被逻辑删除的 Issue（del_flag != 0）不计入任何图表与导出。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraReportServiceImpl implements IJiraReportService {

    /** 累计流图最大时间跨度（天），防止全量回放过大 */
    private static final int CUMULATIVE_MAX_DAYS = 366;

    /** 变更历史中的字段名（与 JiraChangeHistoryService 写入口径一致） */
    private static final String FIELD_STATUS = "状态";
    private static final String FIELD_SPRINT = "Sprint";

    /** 速度图默认取最近 N 个已关闭 Sprint */
    private static final int VELOCITY_DEFAULT_COUNT = 6;

    private static final Map<String, String> CATEGORY_LABELS = Map.of(
            JiraConstants.CATEGORY_TODO, "待办",
            JiraConstants.CATEGORY_DOING, "进行中",
            JiraConstants.CATEGORY_DONE, "完成");

    private final JiraIssueMapper issueMapper;
    private final JiraChangeHistoryMapper historyMapper;
    private final JiraSprintMapper sprintMapper;
    private final JiraStatusMapper statusMapper;
    private final IJiraProjectService projectService;

    // ==================== 仪表盘 ====================

    @Override
    public Map<String, Object> dashboard(Long projectId, String beginDate, String endDate) {
        // 仪表盘与 Issue 列表同口径：不做项目可见性强校验，由查询按数据权限过滤
        // （超管全量 / 成员项目内 / 非成员仅被指派给自己的）
        boolean admin = SecurityUtils.isSuperAdmin();
        Long userId = SecurityUtils.getUserId();

        // 1. 状态类别分布（环形，中心显示总数）
        Map<String, Long> catCount = categoryCount(
                issueMapper.selectCategoryStat(projectId, admin, userId));
        long total = catCount.values().stream().mapToLong(Long::longValue).sum();
        List<Map<String, Object>> category = new ArrayList<>();
        for (String c : List.of(JiraConstants.CATEGORY_TODO,
                JiraConstants.CATEGORY_DOING, JiraConstants.CATEGORY_DONE)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("category", c);
            item.put("name", CATEGORY_LABELS.get(c));
            item.put("value", catCount.get(c));
            category.add(item);
        }

        // 2. 按经办人分布（条形）+ 3. 按优先级分布
        List<Map<String, Object>> byAssignee = statRows(issueMapper.selectAssigneeStat(projectId, admin, userId));
        List<Map<String, Object>> byPriority = new ArrayList<>();
        Map<String, Long> priorityCount = new HashMap<>();
        for (Map<String, Object> row : issueMapper.selectPriorityStat(projectId, admin, userId)) {
            priorityCount.put(String.valueOf(cell(row, "priority")), ((Number) cell(row, "cnt")).longValue());
        }
        for (String p : List.of("HIGHEST", "HIGH", "MEDIUM", "LOW", "LOWEST")) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", p);
            item.put("value", priorityCount.getOrDefault(p, 0L));
            byPriority.add(item);
        }

        // 4. 周期内新增/完成趋势（折线）
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("total", total);
        data.put("category", category);
        data.put("byAssignee", byAssignee);
        data.put("byPriority", byPriority);
        data.put("trend", trend(projectId, beginDate, endDate));
        return data;
    }

    /** 周期内每日新增（create_time）与完成（最后一次进入 DONE 类别的状态留痕）计数 */
    private Map<String, Object> trend(Long projectId, String beginDate, String endDate) {
        LocalDate begin = parseDate(beginDate, LocalDate.now().minusDays(13));
        LocalDate end = parseDate(endDate, LocalDate.now());
        if (end.isBefore(begin)) {
            throw new BusinessException("结束日期不能早于开始日期");
        }
        List<LocalDate> dates = dateRange(begin, end);
        Map<LocalDate, long[]> counts = new HashMap<>();
        for (LocalDate d : dates) {
            counts.put(d, new long[2]);
        }

        Map<String, String> categoryByName = statusCategoryByName(projectId);
        Map<Long, List<JiraChangeHistory>> eventsByIssue = statusEvents(projectId).stream()
                .collect(Collectors.groupingBy(JiraChangeHistory::getIssueId));
        for (JiraIssue issue : visibleIssues(projectId)) {
            long[] c = counts.get(createdDate(issue));
            if (c != null) {
                c[0]++;
            }
            LocalDate doneDay = lastDoneDate(eventsByIssue.get(issue.getIssueId()), categoryByName);
            if (doneDay != null) {
                long[] d = counts.get(doneDay);
                if (d != null) {
                    d[1]++;
                }
            }
        }
        List<Long> created = new ArrayList<>();
        List<Long> done = new ArrayList<>();
        for (LocalDate d : dates) {
            created.add(counts.get(d)[0]);
            done.add(counts.get(d)[1]);
        }
        Map<String, Object> trend = new LinkedHashMap<>();
        trend.put("beginDate", begin.toString());
        trend.put("endDate", end.toString());
        trend.put("dates", dates.stream().map(LocalDate::toString).collect(Collectors.toList()));
        trend.put("created", created);
        trend.put("done", done);
        return trend;
    }

    // ==================== 燃尽图 ====================

    @Override
    public Map<String, Object> burndown(Long sprintId, String metric, Boolean skipWeekend) {
        JiraSprint sprint = requireSprint(sprintId);
        projectService.assertProjectVisible(sprint.getProjectId());
        if (JiraConstants.SPRINT_PLANNED.equals(sprint.getStatus())) {
            throw new BusinessException("Sprint 尚未启动，无燃尽图数据");
        }
        boolean hours = "HOURS".equalsIgnoreCase(StrUtil.blankToDefault(metric, "COUNT"));

        List<ReplayItem> scope = sprintScope(sprint);
        LocalDate start = sprint.getStartDate() != null ? sprint.getStartDate() : LocalDate.now();
        LocalDate end;
        if (JiraConstants.SPRINT_CLOSED.equals(sprint.getStatus())) {
            // 关闭后时间轴固定：截至计划结束日与关闭日的较早者（提前关闭不画到未来），数据不再随当天变化
            LocalDate closeDay = sprint.getClosedAt() != null ? sprint.getClosedAt().toLocalDate()
                    : LocalDate.now();
            end = sprint.getEndDate() != null && !sprint.getEndDate().isAfter(closeDay)
                    ? sprint.getEndDate() : closeDay;
        } else {
            // 进行中：当天数据为准
            end = sprint.getEndDate() != null && sprint.getEndDate().isBefore(LocalDate.now())
                    ? sprint.getEndDate() : LocalDate.now();
        }
        if (end.isBefore(start)) {
            end = start;
        }
        List<LocalDate> dates = dateRange(start, end);
        if (Boolean.TRUE.equals(skipWeekend)) {
            dates.removeIf(d -> d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY);
        }

        // 实际剩余线：每日末「在 Sprint 内且未完成」的工作量（Issue 数或预估工时合计）
        List<Number> actual = new ArrayList<>();
        for (LocalDate day : dates) {
            int count = 0;
            BigDecimal sum = BigDecimal.ZERO;
            for (ReplayItem item : scope) {
                if (item.inSprintAt(day) && !JiraConstants.CATEGORY_DONE.equals(item.categoryAt(day))) {
                    count++;
                    if (item.getEstimateHours() != null) {
                        sum = sum.add(item.getEstimateHours());
                    }
                }
            }
            actual.add(hours ? sum.setScale(1, RoundingMode.HALF_UP).doubleValue() : count);
        }

        // 理想线：首日剩余量线性燃尽至 0
        double totalValue = actual.isEmpty() ? 0 : actual.get(0).doubleValue();
        int n = dates.size();
        List<Number> ideal = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double v = n <= 1 ? 0 : totalValue * (n - 1 - i) / (n - 1);
            ideal.add(BigDecimal.valueOf(v).setScale(1, RoundingMode.HALF_UP).doubleValue());
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("sprint", sprintInfo(sprint));
        data.put("metric", hours ? "HOURS" : "COUNT");
        data.put("dates", dates.stream().map(LocalDate::toString).collect(Collectors.toList()));
        data.put("actual", actual);
        data.put("ideal", ideal);
        data.put("total", totalValue);
        return data;
    }

    // ==================== 速度图 ====================

    @Override
    public Map<String, Object> velocity(Long projectId, Integer count, String metric) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        projectService.assertProjectVisible(projectId);
        boolean hours = "HOURS".equalsIgnoreCase(StrUtil.blankToDefault(metric, "COUNT"));
        int limit = count == null || count <= 0 ? VELOCITY_DEFAULT_COUNT : Math.min(count, 24);

        List<JiraSprint> closed = sprintMapper.selectSprintList(projectId).stream()
                .filter(s -> JiraConstants.SPRINT_CLOSED.equals(s.getStatus()))
                .sorted(Comparator.comparing(JiraSprint::getClosedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(limit)
                .collect(Collectors.toList());

        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal sum = BigDecimal.ZERO;
        for (JiraSprint sprint : closed) {
            LocalDate closeDay = sprint.getClosedAt() != null ? sprint.getClosedAt().toLocalDate()
                    : (sprint.getEndDate() != null ? sprint.getEndDate() : LocalDate.now());
            int completed = 0;
            BigDecimal hoursSum = BigDecimal.ZERO;
            for (ReplayItem item : sprintScope(sprint)) {
                LocalDate doneDay = item.lastDoneDay();
                // 关闭时刻已完成的 Issue 计入速度（完成日缺失时按当前 DONE 类别兜底）
                boolean done = doneDay == null
                        ? JiraConstants.CATEGORY_DONE.equals(item.categoryAt(closeDay))
                        : !doneDay.isAfter(closeDay);
                if (done) {
                    completed++;
                    if (item.getEstimateHours() != null) {
                        hoursSum = hoursSum.add(item.getEstimateHours());
                    }
                }
            }
            Map<String, Object> row = sprintInfo(sprint);
            row.put("value", hours ? hoursSum.setScale(1, RoundingMode.HALF_UP).doubleValue() : completed);
            rows.add(row);
            sum = sum.add(hours ? hoursSum : BigDecimal.valueOf(completed));
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("metric", hours ? "HOURS" : "COUNT");
        data.put("sprints", rows);
        data.put("average", rows.isEmpty() ? 0
                : sum.divide(BigDecimal.valueOf(rows.size()), 1, RoundingMode.HALF_UP).doubleValue());
        // 少于 2 个 Sprint 时前端显示占位提示（spec velocity）
        data.put("enough", rows.size() >= 2);
        return data;
    }

    // ==================== 累计流图 ====================

    @Override
    public Map<String, Object> cumulative(Long projectId, String beginDate, String endDate) {
        // 与 Issue 列表同口径：数据权限在 Mapper 三参数过滤，非成员仅回放被指派给自己的 Issue
        LocalDate begin = parseDate(beginDate, LocalDate.now().minusDays(29));
        LocalDate end = parseDate(endDate, LocalDate.now());
        if (end.isBefore(begin)) {
            throw new BusinessException("结束日期不能早于开始日期");
        }
        if (begin.plusDays(CUMULATIVE_MAX_DAYS).isBefore(end)) {
            throw new BusinessException("时间范围不能超过 " + CUMULATIVE_MAX_DAYS + " 天");
        }

        List<LocalDate> dates = dateRange(begin, end);
        Map<String, long[]> counts = new HashMap<>();
        for (String c : List.of(JiraConstants.CATEGORY_TODO,
                JiraConstants.CATEGORY_DOING, JiraConstants.CATEGORY_DONE)) {
            counts.put(c, new long[dates.size()]);
        }

        Map<String, String> categoryByName = statusCategoryByName(projectId);
        Map<Long, List<JiraChangeHistory>> eventsByIssue = statusEvents(projectId).stream()
                .collect(Collectors.groupingBy(JiraChangeHistory::getIssueId));
        for (JiraIssue issue : visibleIssues(projectId)) {
            ReplayItem item = new ReplayItem(issue, null, null, categoryByName,
                    eventsByIssue.getOrDefault(issue.getIssueId(), List.of()), List.of());
            LocalDate created = item.getCreated();
            for (int i = 0; i < dates.size(); i++) {
                LocalDate day = dates.get(i);
                if (created != null && !created.isAfter(day)) {
                    long[] arr = counts.get(item.categoryAt(day));
                    if (arr != null) {
                        arr[i]++;
                    }
                }
            }
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("beginDate", begin.toString());
        data.put("endDate", end.toString());
        data.put("dates", dates.stream().map(LocalDate::toString).collect(Collectors.toList()));
        for (String c : List.of(JiraConstants.CATEGORY_TODO,
                JiraConstants.CATEGORY_DOING, JiraConstants.CATEGORY_DONE)) {
            List<Long> series = new ArrayList<>();
            for (long v : counts.get(c)) {
                series.add(v);
            }
            data.put(c, series);
        }
        return data;
    }

    // ==================== 按日回放核心 ====================

    /**
     * Sprint 参与范围：当前在 Sprint 的 Issue + 曾进入过该 Sprint 又被移出的 Issue
     * （关闭时未完成项移回 Backlog / 移入下个 Sprint，凭「Sprint」留痕回放成员区间，
     * 保证已关闭 Sprint 的燃尽口径固定）
     */
    private List<ReplayItem> sprintScope(JiraSprint sprint) {
        boolean admin = SecurityUtils.isSuperAdmin();
        Long userId = SecurityUtils.getUserId();
        Map<String, String> categoryByName = statusCategoryByName(sprint.getProjectId());

        JiraIssue q = new JiraIssue();
        q.setSprintId(sprint.getSprintId());
        List<JiraIssue> inSprint = issueMapper.selectIssueList(q, admin, userId);

        // 曾被移出本 Sprint 的 Issue（「Sprint」留痕 old 值 = 本 Sprint 名称）
        List<JiraChangeHistory> sprintEvents = historyMapper.selectProjectFieldChanges(
                sprint.getProjectId(), FIELD_SPRINT, admin, userId);
        List<Long> leftIds = new ArrayList<>();
        for (JiraChangeHistory event : sprintEvents) {
            if (sprint.getName() != null && sprint.getName().equals(event.getOldValue())
                    && !containsId(inSprint, event.getIssueId())) {
                leftIds.add(event.getIssueId());
            }
        }
        List<JiraIssue> leftIssues = leftIds.isEmpty() ? List.of()
                : issueMapper.selectIssuesByIds(leftIds, admin, userId);

        List<JiraChangeHistory> statusEvents = statusEvents(sprint.getProjectId());
        Map<Long, List<JiraChangeHistory>> statusByIssue = statusEvents.stream()
                .collect(Collectors.groupingBy(JiraChangeHistory::getIssueId));
        Map<Long, List<JiraChangeHistory>> sprintByIssue = sprintEvents.stream()
                .filter(e -> sprint.getName() != null
                        && (sprint.getName().equals(e.getOldValue())
                        || sprint.getName().equals(e.getNewValue())))
                .collect(Collectors.groupingBy(JiraChangeHistory::getIssueId));

        List<ReplayItem> scope = new ArrayList<>();
        for (JiraIssue issue : inSprint) {
            scope.add(new ReplayItem(issue, sprint.getSprintId(), sprint.getName(), categoryByName,
                    statusByIssue.getOrDefault(issue.getIssueId(), List.of()),
                    sprintByIssue.getOrDefault(issue.getIssueId(), List.of())));
        }
        for (JiraIssue issue : leftIssues) {
            scope.add(new ReplayItem(issue, sprint.getSprintId(), sprint.getName(), categoryByName,
                    statusByIssue.getOrDefault(issue.getIssueId(), List.of()),
                    sprintByIssue.getOrDefault(issue.getIssueId(), List.of())));
        }
        return scope;
    }

    /**
     * 单个 Issue 的按日回放：状态类别时点 + Sprint 成员时点
     */
    static final class ReplayItem {
        private final Long issueId;
        private final LocalDate created;
        private final BigDecimal estimateHours;
        private final String currentCategory;
        private final boolean currentlyInSprint;
        private final String sprintName;
        private final Map<String, String> categoryByName;
        /** 「状态」留痕（时间正序） */
        private final List<JiraChangeHistory> statusEvents;
        /** 本 Sprint 成员留痕（时间正序） */
        private final List<JiraChangeHistory> sprintEvents;

        ReplayItem(JiraIssue issue, Long sprintId, String sprintName, Map<String, String> categoryByName,
                   List<JiraChangeHistory> statusEvents, List<JiraChangeHistory> sprintEvents) {
            this.issueId = issue.getIssueId();
            this.created = createdDate(issue);
            this.estimateHours = issue.getEstimateHours();
            this.currentCategory = StrUtil.blankToDefault(issue.getStatusCategory(),
                    JiraConstants.CATEGORY_TODO);
            this.currentlyInSprint = sprintId == null || (issue.getSprintId() != null
                    && issue.getSprintId().equals(sprintId));
            this.sprintName = sprintName;
            this.categoryByName = categoryByName;
            this.statusEvents = sortByTime(statusEvents);
            this.sprintEvents = sortByTime(sprintEvents);
        }

        Long getIssueId() {
            return issueId;
        }

        LocalDate getCreated() {
            return created;
        }

        BigDecimal getEstimateHours() {
            return estimateHours;
        }

        /**
         * 当日末状态类别：按「状态」留痕回放（创建即待办，Issue 只能在待办类状态下创建）；
         * 无留痕时回退当前类别（种子数据容错）
         *
         * @return TODO / DOING / DONE；当日 Issue 尚不存在时返回 null
         */
        String categoryAt(LocalDate day) {
            if (created != null && created.isAfter(day)) {
                return null;
            }
            if (statusEvents.isEmpty()) {
                return currentCategory;
            }
            String category = null;
            boolean seen = false;
            for (JiraChangeHistory event : statusEvents) {
                LocalDate eventDay = eventDay(event);
                if (eventDay == null) {
                    continue;
                }
                if (eventDay.isAfter(day)) {
                    break;
                }
                seen = true;
                String mapped = categoryByName.get(event.getNewValue());
                if (mapped != null) {
                    category = mapped;
                }
            }
            // 已有留痕但当日尚未发生任何转迁：Issue 创建于待办类别
            return seen ? category : JiraConstants.CATEGORY_TODO;
        }

        /** 最近一次进入 DONE 类别的日期（从未完成返回 null） */
        LocalDate lastDoneDay() {
            LocalDate doneDay = null;
            for (JiraChangeHistory event : statusEvents) {
                if (JiraConstants.CATEGORY_DONE.equals(categoryByName.get(event.getNewValue()))) {
                    doneDay = eventDay(event);
                }
            }
            return doneDay;
        }

        /**
         * 当日末是否在本 Sprint：按「Sprint」留痕回放成员区间
         * （new = 本 Sprint 名称 → 进入；old = 本 Sprint 名称 → 移出）。
         * 首个相关事件之前：若首个事件是「移出」则视为此前在（创建即入迭代），否则视为此前不在。
         */
        boolean inSprintAt(LocalDate day) {
            if (created != null && created.isAfter(day)) {
                return false;
            }
            if (sprintEvents.isEmpty()) {
                return currentlyInSprint;
            }
            // 首个相关事件前的基准状态
            boolean state = isExit(sprintEvents.get(0));
            for (JiraChangeHistory event : sprintEvents) {
                LocalDate eventDay = eventDay(event);
                if (eventDay == null || eventDay.isAfter(day)) {
                    continue;
                }
                if (sprintName != null && sprintName.equals(trim(event.getNewValue()))) {
                    state = true;
                } else if (sprintName != null && sprintName.equals(trim(event.getOldValue()))) {
                    state = false;
                }
            }
            return state;
        }

        private boolean isExit(JiraChangeHistory event) {
            return sprintName != null && sprintName.equals(trim(event.getOldValue()));
        }

        private static String trim(String value) {
            return value == null ? "" : value.trim();
        }

        private static List<JiraChangeHistory> sortByTime(List<JiraChangeHistory> events) {
            return events.stream()
                    .sorted(Comparator.comparing(JiraChangeHistory::getCreateTime,
                            Comparator.nullsLast(Comparator.naturalOrder())))
                    .collect(Collectors.toList());
        }
    }

    // ==================== 私有辅助 ====================

    private JiraSprint requireSprint(Long sprintId) {
        if (sprintId == null) {
            throw new BusinessException("Sprint ID 不能为空");
        }
        JiraSprint sprint = sprintMapper.selectById(sprintId);
        if (sprint == null) {
            throw new BusinessException("Sprint 不存在或已被删除");
        }
        return sprint;
    }

    /** 当前用户可见的 Issue（del_flag = 0，数据权限三参数） */
    private List<JiraIssue> visibleIssues(Long projectId) {
        JiraIssue q = new JiraIssue();
        if (projectId != null) {
            q.setProjectId(projectId);
        }
        return issueMapper.selectIssueList(q, SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
    }

    /** 项目内状态名 → 类别映射（留痕的 new_value 为状态名） */
    private Map<String, String> statusCategoryByName(Long projectId) {
        List<JiraStatus> statuses = statusMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<JiraStatus>()
                        .eq(projectId != null, JiraStatus::getProjectId, projectId));
        return statuses.stream().collect(Collectors.toMap(
                JiraStatus::getName, s -> StrUtil.blankToDefault(s.getCategory(),
                        JiraConstants.CATEGORY_TODO), (a, b) -> a));
    }

    /** 项目内「状态」留痕（时间正序，仅未被删除的 Issue） */
    private List<JiraChangeHistory> statusEvents(Long projectId) {
        return historyMapper.selectProjectFieldChanges(projectId, FIELD_STATUS,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
    }

    /** 某日之前最后一次进入 DONE 类别的日期（趋势「完成」口径） */
    private static LocalDate lastDoneDate(List<JiraChangeHistory> events, Map<String, String> categoryByName) {
        if (events == null || events.isEmpty()) {
            return null;
        }
        LocalDate doneDay = null;
        for (JiraChangeHistory event : events) {
            if (JiraConstants.CATEGORY_DONE.equals(categoryByName.get(event.getNewValue()))) {
                LocalDate day = eventDay(event);
                if (day != null && (doneDay == null || day.isAfter(doneDay))) {
                    doneDay = day;
                }
            }
        }
        return doneDay;
    }

    private static LocalDate createdDate(JiraIssue issue) {
        LocalDateTime time = issue.getCreateTime();
        return time == null ? null : time.toLocalDate();
    }

    private static LocalDate eventDay(JiraChangeHistory event) {
        LocalDateTime time = event.getCreateTime();
        return time == null ? null : time.toLocalDate();
    }

    private static Map<String, Long> categoryCount(List<Map<String, Object>> rows) {
        Map<String, Long> count = new HashMap<>();
        count.put(JiraConstants.CATEGORY_TODO, 0L);
        count.put(JiraConstants.CATEGORY_DOING, 0L);
        count.put(JiraConstants.CATEGORY_DONE, 0L);
        for (Map<String, Object> row : rows) {
            count.put(String.valueOf(cell(row, "category")), ((Number) cell(row, "cnt")).longValue());
        }
        return count;
    }

    private static List<Map<String, Object>> statRows(List<Map<String, Object>> rows) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", cell(row, "name"));
            item.put("value", ((Number) cell(row, "cnt")).longValue());
            list.add(item);
        }
        return list;
    }

    /** 聚合结果 Map 取值：H2 结果标签大写、MySQL 小写，按 key 忽略大小写兼容两者 */
    private static Object cell(Map<String, Object> row, String key) {
        Object value = row.get(key);
        if (value != null) {
            return value;
        }
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (key.equalsIgnoreCase(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static Map<String, Object> sprintInfo(JiraSprint sprint) {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("sprintId", sprint.getSprintId());
        info.put("name", sprint.getName());
        info.put("startDate", sprint.getStartDate() == null ? null : sprint.getStartDate().toString());
        info.put("endDate", sprint.getEndDate() == null ? null : sprint.getEndDate().toString());
        info.put("closedAt", sprint.getClosedAt() == null ? null : sprint.getClosedAt().toString());
        info.put("status", sprint.getStatus());
        return info;
    }

    private static List<LocalDate> dateRange(LocalDate begin, LocalDate end) {
        List<LocalDate> dates = new ArrayList<>();
        LocalDate d = begin;
        while (!d.isAfter(end)) {
            dates.add(d);
            d = d.plusDays(1);
        }
        return dates;
    }

    private static LocalDate parseDate(String raw, LocalDate fallback) {
        if (StrUtil.isBlank(raw)) {
            return fallback;
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (Exception e) {
            throw new BusinessException("日期格式不合法（应为 yyyy-MM-dd）：" + raw);
        }
    }

    private static boolean containsId(List<JiraIssue> issues, Long id) {
        for (JiraIssue issue : issues) {
            if (issue.getIssueId().equals(id)) {
                return true;
            }
        }
        return false;
    }
}
