package com.aip.platform.jira.util;

import java.util.List;
import java.util.Map;

/**
 * Backlog / 看板列排序键计算（design D4）
 *
 * <p>策略：DOUBLE 中值插入——放到两张卡片之间取 {@code (a+b)/2}；
 * 首位插入取 {@code next - GAP}，尾部追加取 {@code prev + GAP}；
 * 检测到相邻差值 &lt; {@link #MIN_GAP}（或中值无法与相邻键区分）时，
 * 对该 Backlog/列整段重整为 1000 间隔后重算插入位。</p>
 */
public final class JiraRanks {

    /** 相邻排序键间距不足阈值（小于该差值即触发整段重整） */
    public static final double MIN_GAP = 1e-6;

    private JiraRanks() {
    }

    /**
     * 插入位排序键
     *
     * @param prev 目标位置上一张卡的排序键（null = 插在最前且无上界）
     * @param next 目标位置下一张卡的排序键（null = 追加到末尾）
     */
    public static double between(Double prev, Double next) {
        if (prev == null && next == null) {
            return gap(1);
        }
        if (prev == null) {
            return next - gap(1);
        }
        if (next == null) {
            return prev + gap(1);
        }
        return (prev + next) / 2.0;
    }

    /** 相邻差值是否已不足以再插入（需整段重整） */
    public static boolean needsRebalance(Double prev, Double next) {
        if (prev == null || next == null) {
            return false;
        }
        if (Math.abs(next - prev) < MIN_GAP) {
            return true;
        }
        // 兜底：极端数值下中值与相邻键重合（浮点精度耗尽）
        double mid = (prev + next) / 2.0;
        return mid == prev || mid == next;
    }

    /**
     * 整段重整：按现有顺序以 1000 间隔重新分配排序键。
     *
     * @return 重整后的排序键（与 orderedIds 一一对应）
     */
    public static List<Double> rebalance(int count) {
        java.util.ArrayList<Double> ranks = new java.util.ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ranks.add(gap(i + 1));
        }
        return ranks;
    }

    /**
     * 计算移动后的新排序键；若目标位相邻间距不足则给出整段重整方案。
     *
     * @param orderedIds 目标段（列/Backlog）按当前顺序排列的 Issue ID（不含被移动卡）
     * @param ranks      orderedIds 对应的当前排序键
     * @param prevId     目标位置上一张卡（null = 最前/空段首）
     * @param nextId     目标位置下一张卡（null = 末尾）
     * @return 新排序键 + 需要整段重整时各卡的新键（无需重整为空 Map）
     */
    public static RankResult resolve(List<Long> orderedIds, Map<Long, Double> ranks,
                                     Long prevId, Long nextId) {
        Double prev = prevId == null ? null : ranks.get(prevId);
        Double next = nextId == null ? null : ranks.get(nextId);
        Map<Long, Double> rebalanced = Map.of();
        if (prevId != null && prev == null) {
            throw new IllegalArgumentException("上一张卡不在目标段内");
        }
        if (nextId != null && next == null) {
            throw new IllegalArgumentException("下一张卡不在目标段内");
        }
        if (needsRebalance(prev, next)) {
            // 整段重整为 1000 间隔（保持现顺序），再基于新键计算插入位
            List<Double> newRanks = rebalance(orderedIds.size());
            rebalanced = new java.util.LinkedHashMap<>();
            for (int i = 0; i < orderedIds.size(); i++) {
                rebalanced.put(orderedIds.get(i), newRanks.get(i));
            }
            prev = prevId == null ? null : rebalanced.get(prevId);
            next = nextId == null ? null : rebalanced.get(nextId);
        }
        return new RankResult(between(prev, next), rebalanced);
    }

    /** 间隔键：第 n 位为 n * 1000 */
    public static double gap(int n) {
        return n * 1000.0;
    }

    /**
     * 排序结果：新键 + 可选的整段重整键
     */
    public record RankResult(double newRank, Map<Long, Double> rebalanced) {
    }
}
