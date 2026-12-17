package com.aip.platform.tools.core;

import java.util.regex.Pattern;

/**
 * 工具名称清洗（design D7 / 6.7）
 *
 * <p>function calling 要求工具名匹配 {@code ^[a-zA-Z0-9_-]{1,64}$}：
 * 非法字符替换为下划线，超长截断到 64。原始引用由 ToolHandle.originalRef 保留。</p>
 */
public final class ToolNameSanitizer {

    private static final Pattern ILLEGAL = Pattern.compile("[^a-zA-Z0-9_-]");

    private static final int MAX_LENGTH = 64;

    private ToolNameSanitizer() {
    }

    /** 清洗工具名：非法字符 → 下划线，截断到 64；空名兜底为 tool */
    public static String sanitize(String raw) {
        if (raw == null || raw.isBlank()) {
            return "tool";
        }
        String cleaned = ILLEGAL.matcher(raw.trim()).replaceAll("_");
        if (cleaned.length() > MAX_LENGTH) {
            cleaned = cleaned.substring(0, MAX_LENGTH);
        }
        return cleaned;
    }
}
