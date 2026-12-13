package com.aip.platform.pm.util;

import com.aip.platform.common.BusinessException;

import java.util.Set;

/**
 * 议题层级与类型校验
 */
public final class IssueHierarchyValidator {

    private static final Set<String> ISSUE_TYPES = Set.of("EPIC", "STORY", "TASK", "BUG");

    private static final Set<String> SEVERITIES = Set.of("CRITICAL", "MAJOR", "MINOR");

    private IssueHierarchyValidator() {
    }

    /**
     * 校验议题类型、父议题类型与缺陷严重级别
     */
    public static void validate(String issueType, String parentType, String severity) {
        if (issueType == null || !ISSUE_TYPES.contains(issueType)) {
            throw new BusinessException("议题类型不合法");
        }
        switch (issueType) {
            case "EPIC" -> {
                if (parentType != null) {
                    throw new BusinessException("EPIC 不能设置父议题");
                }
            }
            case "STORY" -> {
                if (!"EPIC".equals(parentType)) {
                    throw new BusinessException("STORY 必须归属于 EPIC");
                }
            }
            case "TASK" -> {
                if (!"STORY".equals(parentType)) {
                    throw new BusinessException("TASK 必须归属于 STORY");
                }
            }
            case "BUG" -> {
                if (!"STORY".equals(parentType) && !"TASK".equals(parentType)) {
                    throw new BusinessException("BUG 必须归属于 STORY 或 TASK");
                }
                if (severity == null || !SEVERITIES.contains(severity)) {
                    throw new BusinessException("BUG 严重级别必填且不合法");
                }
            }
            default -> throw new BusinessException("议题类型不合法");
        }
    }
}
