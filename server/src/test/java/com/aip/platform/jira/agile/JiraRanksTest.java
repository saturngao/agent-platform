package com.aip.platform.jira.agile;

import com.aip.platform.jira.util.JiraRanks;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 排序键计算单元测试（任务 6.2：中值插入 / 首尾插入 / 间距耗尽整段重整）
 */
class JiraRanksTest {

    // ==================== 中值插入 ====================

    @Test
    void betweenTwoCardsUsesMidpoint() {
        assertEquals(1500.0, JiraRanks.between(1000.0, 2000.0));
        assertEquals(1250.0, JiraRanks.between(1000.0, 1500.0));
    }

    @Test
    void insertBeforeFirstUsesGapDownward() {
        assertEquals(0.0, JiraRanks.between(null, 1000.0));
        assertEquals(-500.0, JiraRanks.between(null, 500.0));
    }

    @Test
    void appendAfterLastUsesGapUpward() {
        assertEquals(3000.0, JiraRanks.between(2000.0, null));
    }

    @Test
    void emptySegmentStartsAtFirstGap() {
        assertEquals(1000.0, JiraRanks.between(null, null));
    }

    // ==================== 重整判定 ====================

    @Test
    void gapBelowThresholdNeedsRebalance() {
        assertTrue(JiraRanks.needsRebalance(1000.0, 1000.0 + 5e-7), "差值 < 1e-6 应触发整段重整");
        assertFalse(JiraRanks.needsRebalance(1000.0, 1000.0 + 1e-3));
        assertFalse(JiraRanks.needsRebalance(null, 1000.0));
        assertFalse(JiraRanks.needsRebalance(1000.0, null));
    }

    @Test
    void rebalanceAssignsThousandGaps() {
        List<Double> ranks = JiraRanks.rebalance(4);
        assertEquals(List.of(1000.0, 2000.0, 3000.0, 4000.0), ranks);
    }

    // ==================== resolve：落点排序 ====================

    @Test
    void resolveInsertBetweenNeighbors() {
        List<Long> ids = List.of(1L, 2L, 3L);
        Map<Long, Double> ranks = Map.of(1L, 1000.0, 2L, 2000.0, 3L, 3000.0);
        JiraRanks.RankResult r = JiraRanks.resolve(ids, ranks, 1L, 2L);
        assertEquals(1500.0, r.newRank());
        assertTrue(r.rebalanced().isEmpty(), "间距充足无需重整");
    }

    @Test
    void resolveAppendToTail() {
        List<Long> ids = List.of(1L, 2L);
        Map<Long, Double> ranks = Map.of(1L, 1000.0, 2L, 2000.0);
        assertEquals(3000.0, JiraRanks.resolve(ids, ranks, 2L, null).newRank());
    }

    @Test
    void resolveInsertAtHead() {
        List<Long> ids = List.of(1L, 2L);
        Map<Long, Double> ranks = Map.of(1L, 1000.0, 2L, 2000.0);
        assertEquals(0.0, JiraRanks.resolve(ids, ranks, null, 1L).newRank());
    }

    @Test
    void resolveEmptySegment() {
        assertEquals(1000.0, JiraRanks.resolve(List.of(), Map.of(), null, null).newRank());
    }

    @Test
    void resolveExhaustedGapTriggersWholeSegmentRebalance() {
        // 两卡间距 5e-7（< 1e-6）：整段重整为 1000 间隔，再取新落点
        List<Long> ids = List.of(1L, 2L, 3L);
        Map<Long, Double> ranks = Map.of(1L, 1000.0, 2L, 1000.0 + 5e-7, 3L, 2000.0);
        JiraRanks.RankResult r = JiraRanks.resolve(ids, ranks, 1L, 2L);
        assertEquals(Map.of(1L, 1000.0, 2L, 2000.0, 3L, 3000.0), r.rebalanced(),
                "应保持现有顺序整段重整为 1000 间隔");
        assertEquals(1500.0, r.newRank(), "重整后基于新键计算插入位");
    }

    @Test
    void resolveRepeatedMidpointsEventuallyRebalance() {
        // 连续中值插入逼近精度极限：第 53 次后触发重整兜底
        List<Long> ids = List.of(1L, 2L);
        double a = 1000.0;
        double b = 1001.0;
        double mid = (a + b) / 2.0;
        boolean triggered = false;
        for (int i = 0; i < 60 && !triggered; i++) {
            if (JiraRanks.needsRebalance(a, mid)) {
                triggered = true;
            } else {
                b = mid;
                mid = (a + mid) / 2.0;
            }
        }
        assertTrue(triggered, "中值逼近相邻键时应触发重整（含 mid==prev 兜底）");
    }
}
