package com.aip.platform.jira.util;

import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.entity.JiraIssue;

import java.util.regex.Pattern;

/**
 * JIRA 纯逻辑校验工具（可独立单元测试）
 */
public final class JiraValidators {

    /** 项目键：大写字母数字，长度 2-10 */
    private static final Pattern KEY_PATTERN = Pattern.compile("^[A-Z0-9]{2,10}$");

    /** 标题最大长度 */
    private static final int TITLE_MAX = 200;

    private JiraValidators() {
    }

    /**
     * 归一化项目键：去空白、转大写；不合法抛业务异常
     */
    public static String normalizeKey(String rawKey) {
        String key = rawKey == null ? "" : rawKey.trim().toUpperCase(java.util.Locale.ROOT);
        if (key.isEmpty()) {
            throw new BusinessException("项目键不能为空");
        }
        if (!KEY_PATTERN.matcher(key).matches()) {
            throw new BusinessException("项目键仅支持字母与数字，长度 2-10");
        }
        return key;
    }

    /**
     * 子任务层级校验：只允许「Epic → Issue → 子任务」两层，子任务下不能再挂子任务
     */
    public static void assertSubtaskDepth(JiraIssue parent) {
        if (parent == null) {
            throw new BusinessException("父 Issue 不存在");
        }
        if (parent.getParentId() != null && parent.getParentId() > 0) {
            throw new BusinessException("超出允许的任务层级：子任务下不能再创建子任务");
        }
    }

    /**
     * 拼接 Issue 编号：KEY-n
     */
    public static String buildIssueNo(String projectKey, long seq) {
        if (projectKey == null || projectKey.isBlank() || seq <= 0) {
            throw new BusinessException("Issue 编号生成参数不合法");
        }
        return projectKey + "-" + seq;
    }

    /**
     * Issue 标题校验：非空且长度 1-200
     */
    public static void assertTitle(String title) {
        String t = title == null ? "" : title.trim();
        if (t.isEmpty()) {
            throw new BusinessException("Issue 标题不能为空");
        }
        if (t.length() > TITLE_MAX) {
            throw new BusinessException("Issue 标题长度不能超过 " + TITLE_MAX + " 字");
        }
    }
}
