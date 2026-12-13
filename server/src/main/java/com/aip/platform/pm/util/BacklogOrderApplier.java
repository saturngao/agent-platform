package com.aip.platform.pm.util;

import com.aip.platform.common.BusinessException;
import com.aip.platform.pm.entity.PmIssue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Backlog 排序器
 *
 * <p>只改写 backlogOrder，不触碰父子关系、Sprint 或关联字段。</p>
 */
public final class BacklogOrderApplier {

    private BacklogOrderApplier() {
    }

    public static List<PmIssue> apply(List<PmIssue> issues, Long projectId, List<Long> orderedIssueIds) {
        if (projectId == null || orderedIssueIds == null || orderedIssueIds.isEmpty()) {
            throw new BusinessException("项目ID和有序列表不能为空");
        }
        if (issues == null || issues.isEmpty()) {
            throw new BusinessException("待排序议题不存在");
        }

        Map<Long, PmIssue> byId = new HashMap<>();
        for (PmIssue issue : issues) {
            if (issue == null || !projectId.equals(issue.getProjectId())) {
                throw new BusinessException("存在不属于该项目的议题");
            }
            byId.put(issue.getIssueId(), issue);
        }

        List<PmIssue> ordered = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (Long issueId : orderedIssueIds) {
            if (issueId == null || !byId.containsKey(issueId)) {
                throw new BusinessException("议题ID不存在或不属于该项目");
            }
            if (!seen.add(issueId)) {
                throw new BusinessException("议题ID不能重复");
            }
            PmIssue issue = byId.get(issueId);
            if (issue.getDelFlag() != null && issue.getDelFlag() == 2) {
                throw new BusinessException("已删除议题不能参与排序");
            }
            ordered.add(issue);
        }

        for (int i = 0; i < ordered.size(); i++) {
            ordered.get(i).setBacklogOrder(i);
        }
        return ordered;
    }
}
