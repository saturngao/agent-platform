package com.aip.platform.jira.ai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 疑似重复检测候选召回的纯 Java 相似度（字符 bigram Dice 系数）
 */
class JiraTextSimilarityTest {

    @Test
    void similarTitlesGetHighScore() {
        // spec 场景：已有「登录页 500 报错」，再输入「登录页报 500」
        double score = JiraTextSimilarity.similarity("登录页 500 报错", "登录页报 500");
        assertTrue(score >= 0.5, "相似标题应得到较高分数，实际=" + score);
    }

    @Test
    void identicalTextScoresOne() {
        assertEquals(1.0, JiraTextSimilarity.similarity("登录页 500 报错", "登录页 500 报错"));
        assertEquals(1.0, JiraTextSimilarity.similarity("Payment broken", "payment  BROKEN "))
;
    }

    @Test
    void unrelatedTitlesGetLowScore() {
        double score = JiraTextSimilarity.similarity("登录页 500 报错", "支持报表导出");
        assertTrue(score < 0.15, "不相关标题应得到低分，实际=" + score);
    }

    @Test
    void blankOrNullOrTextScoresZero() {
        assertEquals(0.0, JiraTextSimilarity.similarity(null, "任何"));
        assertEquals(0.0, JiraTextSimilarity.similarity("", "任何"));
        assertEquals(0.0, JiraTextSimilarity.similarity("  ", "任何"));
        assertEquals(0.0, JiraTextSimilarity.similarity("任何", null));
    }

    @Test
    void punctuationAndCaseIgnored() {
        double score = JiraTextSimilarity.similarity("Login page, 500 error!", "login page 500 error");
        assertTrue(score >= 0.9, "标点与大小写不应显著影响相似度，实际=" + score);
    }
}
