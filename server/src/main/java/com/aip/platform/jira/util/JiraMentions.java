package com.aip.platform.jira.util;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 评论 @提及解析（design D10 / spec collaboration）
 *
 * <p>语法：{@code @用户名} 或 {@code @昵称}（字母、数字、下划线、连字符、中文）。
 * 解析出的候选名由服务层查 sys_user 精确匹配（用户名优先，昵称兜底）；
 * 不存在的用户按原文保留且不产生通知（MAY 语义）。</p>
 */
public final class JiraMentions {

    /** 用户名/昵称字符集（与平台账号规范一致，含中文昵称） */
    private static final Pattern MENTION = Pattern.compile("@([A-Za-z0-9_\\-\\u4e00-\\u9fa5]+)");

    private JiraMentions() {
    }

    /**
     * 提取评论中全部 @提及候选名（按出现顺序去重）
     */
    public static List<String> extractNames(String content) {
        Set<String> names = new LinkedHashSet<>();
        if (content == null || content.isEmpty()) {
            return new ArrayList<>(names);
        }
        Matcher matcher = MENTION.matcher(content);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return new ArrayList<>(names);
    }
}
