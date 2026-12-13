package com.aip.platform.pm.util;

import com.aip.platform.pm.dto.IssueQueryDTO;
import com.aip.platform.pm.entity.PmIssue;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 议题查询条件过滤
 *
 * <p>纯逻辑组件，便于在不启动 Spring 上下文和数据库的前提下覆盖组合筛选。</p>
 */
public final class IssueQueryFilter {

    private IssueQueryFilter() {
    }

    public static List<PmIssue> apply(List<PmIssue> issues, IssueQueryDTO query) {
        if (issues == null || issues.isEmpty()) {
            return Collections.emptyList();
        }
        if (query == null) {
            return issues;
        }
        return issues.stream()
                .filter(Objects::nonNull)
                .filter(issue -> query.getProjectId() == null || query.getProjectId().equals(issue.getProjectId()))
                .filter(issue -> matches(query.getIssueType(), issue.getIssueType()))
                .filter(issue -> matches(query.getStatus(), issue.getStatus()))
                .filter(issue -> query.getAssigneeId() == null || query.getAssigneeId().equals(issue.getAssigneeId()))
                .filter(issue -> query.getSprintId() == null || query.getSprintId().equals(issue.getSprintId()))
                .toList();
    }

    private static boolean matches(String expected, String actual) {
        if (expected == null || expected.trim().isEmpty()) {
            return true;
        }
        return expected.trim().equalsIgnoreCase(actual);
    }
}
