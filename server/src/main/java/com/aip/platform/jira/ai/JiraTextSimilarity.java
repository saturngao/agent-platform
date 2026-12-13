package com.aip.platform.jira.ai;

import java.util.HashMap;
import java.util.Map;

/**
 * 纯 Java 文本相似度（疑似重复检测的候选召回用，无外部依赖）
 *
 * <p>归一化（小写、剔除空白与标点）后按字符 bigram 计算 Dice 系数，
 * 中文短标题（如「登录页 500 报错」vs「登录页报 500」）效果良好。</p>
 */
public final class JiraTextSimilarity {

    private JiraTextSimilarity() {
    }

    /**
     * 相似度（0~1）：任一为空返回 0，归一化后完全一致返回 1
     */
    public static double similarity(String a, String b) {
        String na = normalize(a);
        String nb = normalize(b);
        if (na.isEmpty() || nb.isEmpty()) {
            return 0.0;
        }
        if (na.equals(nb)) {
            return 1.0;
        }
        return dice(bigramCounts(na), bigramCounts(nb));
    }

    /** 归一化：小写 + 去除空白/标点，仅保留字母数字与中日韩字符 */
    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    /** 字符 bigram 计数 */
    private static Map<String, Integer> bigramCounts(String text) {
        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; i + 1 < text.length(); i++) {
            counts.merge(text.substring(i, i + 2), 1, Integer::sum);
        }
        return counts;
    }

    /** Dice 系数：2|A∩B| / (|A|+|B|)（按多重集交集计算） */
    private static double dice(Map<String, Integer> a, Map<String, Integer> b) {
        long intersection = 0;
        for (Map.Entry<String, Integer> e : a.entrySet()) {
            Integer other = b.get(e.getKey());
            if (other != null) {
                intersection += Math.min(e.getValue(), other);
            }
        }
        return (double) (2 * intersection) / (a.size() + b.size());
    }
}
