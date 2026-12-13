package com.aip.platform.jira.collab;

import com.aip.platform.jira.util.JiraMentions;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @提及解析单元测试（任务 5.7）
 */
class JiraMentionsTest {

    @Test
    void extractsUsernameMentionsInOrder() {
        List<String> names = JiraMentions.extractNames("@lisi 已复现，@zhangwei 看一下");
        assertEquals(List.of("lisi", "zhangwei"), names);
    }

    @Test
    void extractsChineseNicknameMentions() {
        List<String> names = JiraMentions.extractNames("@张伟 你好，@李四 也看下");
        assertEquals(List.of("张伟", "李四"), names);
    }

    @Test
    void deduplicatesRepeatedMentions() {
        assertEquals(List.of("lisi"), JiraMentions.extractNames("@lisi @lisi @lisi"));
    }

    @Test
    void noMentionReturnsEmpty() {
        assertTrue(JiraMentions.extractNames("普通评论，无提及").isEmpty());
        assertTrue(JiraMentions.extractNames(null).isEmpty());
        assertTrue(JiraMentions.extractNames("").isEmpty());
    }

    @Test
    void emailLikeTextYieldsLocalPartCandidateOnly() {
        // a@b.com 只会取 @b 作为候选名，后续由用户表精确匹配过滤（非用户则不产生通知）
        assertEquals(List.of("b"), JiraMentions.extractNames("联系 a@b.com"));
    }

    @Test
    void adjacentPunctuationBoundariesMention() {
        assertEquals(List.of("lisi"), JiraMentions.extractNames("(@lisi)"));
        assertEquals(List.of("lisi"), JiraMentions.extractNames("@lisi，请跟进"));
    }
}
