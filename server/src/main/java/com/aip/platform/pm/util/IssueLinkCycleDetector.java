package com.aip.platform.pm.util;

import com.aip.platform.common.BusinessException;
import com.aip.platform.pm.entity.PmIssueLink;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 议题关联校验与 blocks 闭环检测
 */
public final class IssueLinkCycleDetector {

    private static final Set<String> LINK_TYPES = Set.of("blocks", "relates", "duplicates");

    private IssueLinkCycleDetector() {
    }

    public static void validate(Long fromIssueId, Long toIssueId, String linkType, List<PmIssueLink> existingLinks) {
        if (fromIssueId == null || toIssueId == null) {
            throw new BusinessException("关联议题ID不能为空");
        }
        String type = linkType == null ? null : linkType.trim().toLowerCase(Locale.ROOT);
        if (type == null || !LINK_TYPES.contains(type)) {
            throw new BusinessException("关联类型不合法");
        }
        if (fromIssueId.equals(toIssueId)) {
            throw new BusinessException("议题不能关联到自身");
        }

        Map<Long, List<Long>> blocksGraph = new HashMap<>();
        if (existingLinks != null) {
            for (PmIssueLink link : existingLinks) {
                if (link == null || (link.getDelFlag() != null && link.getDelFlag() == 2)) {
                    continue;
                }
                if (fromIssueId.equals(link.getFromIssueId()) && toIssueId.equals(link.getToIssueId())
                        && type.equals(link.getLinkType())) {
                    throw new BusinessException("相同类型的关联已存在");
                }
                if ("blocks".equals(link.getLinkType()) && link.getFromIssueId() != null
                        && link.getToIssueId() != null) {
                    blocksGraph.computeIfAbsent(link.getFromIssueId(), key -> new ArrayList<>())
                            .add(link.getToIssueId());
                }
            }
        }

        if ("blocks".equals(type) && hasPath(toIssueId, fromIssueId, blocksGraph, new HashSet<>())) {
            throw new BusinessException("blocks 关联存在循环依赖");
        }
    }

    private static boolean hasPath(Long current, Long target, Map<Long, List<Long>> graph, Set<Long> visited) {
        if (current == null || !visited.add(current)) {
            return false;
        }
        if (current.equals(target)) {
            return true;
        }
        List<Long> next = graph.getOrDefault(current, List.of());
        for (Long candidate : next) {
            if (hasPath(candidate, target, graph, visited)) {
                return true;
            }
        }
        return false;
    }
}
