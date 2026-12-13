package com.aip.platform.pm.util;

import com.aip.platform.common.BusinessException;
import com.aip.platform.pm.entity.PmIssue;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Sprint 状态流转与完成策略
 *
 * <p>纯逻辑组件：校验状态流转与日期区间，并计算完成 Sprint 后需要回到 Backlog 的议题。</p>
 */
public final class SprintCompletionPolicy {

    private static final Set<String> STATUSES = Set.of("PLANNED", "ACTIVE", "COMPLETED");

    private SprintCompletionPolicy() {
    }

    public static void validateTransition(String from, String to) {
        if (from == null || to == null || !STATUSES.contains(from) || !STATUSES.contains(to)) {
            throw new BusinessException("Sprint状态不合法");
        }
        if ("PLANNED".equals(from) && "ACTIVE".equals(to)) {
            return;
        }
        if ("ACTIVE".equals(from) && "COMPLETED".equals(to)) {
            return;
        }
        throw new BusinessException("Sprint状态流转不合法");
    }

    public static void validateDates(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            throw new BusinessException("Sprint开始日期和结束日期不能为空");
        }
        if (endDate.isBefore(startDate)) {
            throw new BusinessException("Sprint结束日期不能早于开始日期");
        }
    }

    /**
     * 返回未完成议题并将它们的 sprintId 清空；已完成议题留在 Sprint 中，所有议题状态保持不变。
     */
    public static List<PmIssue> applyCompletion(List<PmIssue> issues) {
        if (issues == null || issues.isEmpty()) {
            return Collections.emptyList();
        }
        return issues.stream()
                .filter(Objects::nonNull)
                .filter(issue -> !"DONE".equals(issue.getStatus()))
                .map(issue -> {
                    issue.setSprintId(null);
                    return issue;
                })
                .toList();
    }
}
