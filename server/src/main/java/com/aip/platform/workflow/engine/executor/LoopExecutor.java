package com.aip.platform.workflow.engine.executor;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.GraphScheduler;
import com.aip.platform.workflow.engine.NodeData;
import com.aip.platform.workflow.engine.NodeExecutor;
import com.aip.platform.workflow.engine.NodeType;
import com.aip.platform.workflow.engine.WorkflowContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Semaphore;

/**
 * 循环节点执行器（4.2，design D2：循环=子图+子调度器）
 *
 * <p>data 约定：</p>
 * <ul>
 *   <li>{@code body}：循环体子图（{nodes,edges}，Map 形式）</li>
 *   <li>{@code mode}：{@code while}（按条件重复）/ {@code forEach}（按数组逐项，默认）</li>
 *   <li>{@code items}（forEach）：数组来源表达式（纯占位符 {@code {{list}}} 时保留原始数组类型）</li>
 *   <li>{@code breakCondition}（while）：每轮结束后渲染求值，非空且非 false/0/no 视为成立退出</li>
 *   <li>{@code maxIterations}：最大迭代次数（默认 10，达到不算失败）</li>
 *   <li>{@code concurrency}（forEach）：并发度（默认 1，输出顺序与输入一致）</li>
 * </ul>
 *
 * <p>每轮迭代为子图构造一个子调度器（与父图共用执行器注册表与线程池），子上下文注入
 * {@code item}/{@code index}/{@code iteration} 且读取穿透父级（variable-system spec）。
 * 节点输出 {@code {items, iterations}}（forEach 含 {@code count}）。</p>
 */
@Slf4j
@Component
public class LoopExecutor implements NodeExecutor {

    /** 默认最大迭代次数（防配置缺失打死循环） */
    private static final int DEFAULT_MAX_ITERATIONS = 10;

    /** forEach 默认并发度（1 = 顺序） */
    private static final int DEFAULT_CONCURRENCY = 1;

    private final Executor taskExecutor;
    private final ObjectMapper objectMapper;
    /** 子图执行器注册表（type → executor），构造时收集全部执行器 */
    private final Map<String, NodeExecutor> executors;

    public LoopExecutor(@Qualifier("taskExecutor") Executor taskExecutor,
                        ObjectMapper objectMapper,
                        List<NodeExecutor> executorList) {
        this.taskExecutor = taskExecutor;
        this.objectMapper = objectMapper;
        Map<String, NodeExecutor> map = new LinkedHashMap<>();
        if (executorList != null) {
            executorList.forEach(e -> map.put(e.getType(), e));
        }
        // Spring 集合注入会排除 bean 自身（findAutowireCandidates 的 beanName 排除规则），
        // 嵌套循环（循环体里再放循环节点）会拿不到 LOOP 执行器，这里手动自注册补齐
        map.put(getType(), this);
        this.executors = map;
    }

    @Override
    public String getType() {
        return NodeType.LOOP.getCode();
    }

    @Override
    public void execute(GraphNode node, WorkflowContext context) {
        Map<String, Object> data = NodeData.of(node);
        GraphDef body = parseBody(node, data.get("body"));
        String mode = NodeData.str(data.get("mode"));
        if (mode.isEmpty()) {
            mode = "forEach";
        }
        int maxIterations = clamp(NodeData.toInteger(data.get("maxIterations")), 1, 100, DEFAULT_MAX_ITERATIONS);

        if ("while".equalsIgnoreCase(mode)) {
            executeWhile(node, body, data, context, maxIterations);
        } else {
            executeForEach(node, body, data, context, maxIterations);
        }
    }

    // ============================ while 模式 ============================

    /** while：每轮一个子调度器跑一遍子图，轮末求值 breakCondition（可引用循环体内节点输出） */
    private void executeWhile(GraphNode node, GraphDef body, Map<String, Object> data,
                              WorkflowContext context, int maxIterations) {
        String breakExpr = NodeData.str(data.get("breakCondition"));
        List<Object> items = new ArrayList<>();
        int iteration = 0;
        while (iteration < maxIterations) {
            WorkflowContext sub = newSubContext(context, null, iteration, iteration);
            runBody(node, body, sub, iteration);
            items.add(lastBodyOutput(body, sub));
            iteration++;
            if (StrUtil.isNotBlank(breakExpr) && breakHolds(sub, breakExpr)) {
                log.debug("循环节点[{}]第 {} 轮后 break 条件成立，退出", node.getName(), iteration);
                break;
            }
        }
        finish(node, context, items, iteration, iteration >= maxIterations, null);
    }

    // ============================ forEach 模式 ============================

    /** forEach：数组逐项并发（信号量限流），空数组直接输出（循环体不执行） */
    private void executeForEach(GraphNode node, GraphDef body, Map<String, Object> data,
                                WorkflowContext context, int maxIterations) {
        List<?> source = resolveItems(node, context, NodeData.str(data.get("items")));
        if (source.isEmpty()) {
            Map<String, Object> output = new LinkedHashMap<>(4);
            output.put("items", new ArrayList<>());
            output.put("iterations", 0);
            output.put("count", 0);
            context.setNodeOutput(node, output);
            return;
        }
        if (source.size() > maxIterations) {
            throw new BusinessException("循环节点[" + node.getName() + "]入参数组长度 " + source.size()
                    + " 超过最大迭代次数 " + maxIterations + "，请调大 maxIterations");
        }
        int concurrency = clamp(NodeData.toInteger(data.get("concurrency")), 1, 16, DEFAULT_CONCURRENCY);

        List<Object> items = new ArrayList<>(source.size());
        for (int i = 0; i < source.size(); i++) {
            items.add(null);
        }
        List<String> errors = java.util.Collections.synchronizedList(new ArrayList<>());
        Semaphore permits = new Semaphore(concurrency);
        CountDownLatch done = new CountDownLatch(source.size());
        for (int index = 0; index < source.size(); index++) {
            final int i = index;
            final Object item = source.get(i);
            CompletableFuture.runAsync(() -> {
                try {
                    permits.acquire();
                    try {
                        WorkflowContext sub = newSubContext(context, item, i, i);
                        runBody(node, body, sub, i);
                        items.set(i, lastBodyOutput(body, sub));
                    } finally {
                        permits.release();
                    }
                } catch (Exception e) {
                    errors.add("第 " + (i + 1) + " 项失败：" + e.getMessage());
                } finally {
                    done.countDown();
                }
            }, taskExecutor);
        }
        awaitBody(node, done, errors);
        if (!errors.isEmpty()) {
            throw new BusinessException("循环节点[" + node.getName() + "]迭代失败：" + errors.get(0));
        }
        finish(node, context, items, source.size(), false, source.size());
    }

    /** items 数组解析：纯占位符直接取变量值（保留 List 类型）；否则渲染后按 JSON 数组解析 */
    private List<?> resolveItems(GraphNode node, WorkflowContext context, String itemsExpr) {
        if (StrUtil.isBlank(itemsExpr)) {
            throw new BusinessException("循环节点[" + node.getName() + "]forEach 模式必须配置 items（数组来源）");
        }
        String expr = itemsExpr.trim();
        Object value = null;
        if (expr.startsWith("{{") && expr.endsWith("}}") && expr.indexOf("}}", 2) == expr.length() - 2) {
            value = context.getVariable(expr.substring(2, expr.length() - 2).trim());
            if (value instanceof String text) {
                value = parseJsonArray(text);
            }
        } else {
            value = parseJsonArray(context.render(expr));
        }
        if (!(value instanceof List<?> list)) {
            throw new BusinessException("循环节点[" + node.getName() + "]items 解析结果不是数组：" + expr);
        }
        return list;
    }

    /** 等待全部迭代完成（中断视为取消，记错误） */
    private void awaitBody(GraphNode node, CountDownLatch done, List<String> errors) {
        try {
            while (!done.await(1, java.util.concurrent.TimeUnit.SECONDS)) {
                if (Thread.currentThread().isInterrupted()) {
                    errors.add("循环节点[" + node.getName() + "]等待迭代完成时被中断");
                    return;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            errors.add("循环节点[" + node.getName() + "]等待迭代完成时被中断");
        }
    }

    // ============================ 子图执行（子调度器） ============================

    /** 解析循环体子图（Map → GraphDef） */
    private GraphDef parseBody(GraphNode node, Object body) {
        if (body == null) {
            throw new BusinessException("循环节点[" + node.getName() + "]未配置循环体（data.body）");
        }
        if (body instanceof GraphDef def) {
            return def;
        }
        if (body instanceof Map<?, ?>) {
            try {
                @SuppressWarnings("unchecked")
                GraphDef def = objectMapper.convertValue(body, GraphDef.class);
                return def;
            } catch (Exception e) {
                throw new BusinessException("循环节点[" + node.getName() + "]body 子图解析失败：" + e.getMessage());
            }
        }
        throw new BusinessException("循环节点[" + node.getName() + "]body 配置格式不合法");
    }

    /** 构造子上下文：注入 item/index/iteration，变量读取穿透父级 */
    private WorkflowContext newSubContext(WorkflowContext parent, Object item, int index, int iteration) {
        WorkflowContext sub = new WorkflowContext(parent.getInstance(), parent.getParams(),
                objectMapper, parent);
        sub.putVariable("item", item);
        sub.putVariable("index", index);
        sub.putVariable("iteration", iteration);
        // 快照技能列表沿用父级（子图 LLM 节点技能注入）
        sub.setSnapshotSkillIds(parent.getSnapshotSkillIds());
        return sub;
    }

    /** 跑一轮子图：子调度器（与父图共用执行器注册表与线程池） */
    private void runBody(GraphNode node, GraphDef body, WorkflowContext sub, int iteration) {
        GraphScheduler subScheduler = new GraphScheduler(body, sub.getInstance().getInstanceId(),
                taskExecutor, executors::get, new NullSink(), null,
                new GraphScheduler.NodeDefaults());
        try {
            subScheduler.run(sub);
        } catch (Exception e) {
            throw new BusinessException("循环节点[" + node.getName() + "]第 " + (iteration + 1)
                    + " 轮循环体执行失败：" + e.getMessage());
        }
    }

    /** 本轮输出：循环体最后一个非 start 节点（拓扑执行序）的输出 */
    private Object lastBodyOutput(GraphDef body, WorkflowContext sub) {
        Object last = null;
        for (GraphNode n : body.getNodes()) {
            if (n == null || StrUtil.isBlank(n.getId()) || NodeType.of(n.getType()) == NodeType.START) {
                continue;
            }
            Object output = sub.getNodeOutputs().get(n.getId());
            if (output != null) {
                last = output;
            }
        }
        return last;
    }

    /** break 条件求值：渲染后非空、非 false/0/no 视为成立 */
    private boolean breakHolds(WorkflowContext sub, String breakExpr) {
        String rendered = sub.render(breakExpr);
        if (StrUtil.isBlank(rendered)) {
            return false;
        }
        String value = rendered.trim().toLowerCase();
        return !("false".equals(value) || "0".equals(value) || "no".equals(value));
    }

    /** 聚合输出 {items, iterations}（while 达到最大迭代加 maxIterationsReached 标记） */
    private void finish(GraphNode node, WorkflowContext context, List<Object> items,
                        int iterations, boolean hitMax, Integer itemCount) {
        Map<String, Object> output = new LinkedHashMap<>(4);
        output.put("items", items);
        output.put("iterations", iterations);
        if (hitMax) {
            output.put("maxIterationsReached", true);
        }
        if (itemCount != null) {
            output.put("count", itemCount);
        }
        context.setNodeOutput(node, output);
        log.debug("循环节点[{}]完成，iterations={}", node.getName(), iterations);
    }

    /** 数值钳制（null/越界取默认） */
    private int clamp(Integer value, int min, int max, int defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        return Math.max(min, Math.min(max, value));
    }

    /** JSON 数组解析（失败返回 null） */
    private List<?> parseJsonArray(String text) {
        if (StrUtil.isBlank(text)) {
            return null;
        }
        try {
            Object parsed = objectMapper.readValue(text, Object.class);
            if (parsed instanceof List<?> list) {
                return list;
            }
        } catch (Exception ignored) {
            // 非法 JSON → null（调用方给出明确错误）
        }
        return null;
    }

    /** 子调度器节点记录不落库（循环节点的输出统一由外层 wf_node_run 承载） */
    private static class NullSink implements GraphScheduler.NodeRunSink {
        @Override
        public void insert(com.aip.platform.workflow.entity.WfNodeRun run) {
            // 循环体节点不单独落 wf_node_run（iteration 维度的记录由 11.10 前端按输出渲染）
        }

        @Override
        public void update(com.aip.platform.workflow.entity.WfNodeRun run) {
            // 同上
        }
    }
}
